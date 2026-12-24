<#
.SYNOPSIS
    One-command local build & signature verification script for XiaomiTool China (Windows PowerShell 5.1).
.EXAMPLE
    .\scripts\build.ps1
    .\scripts\build.ps1 -DebugBuild
    .\scripts\build.ps1 -Install
    .\scripts\build.ps1 -Clean
#>
param(
    [switch]$Debug,
    [switch]$Install,
    [switch]$Clean,
    [switch]$SkipTests
)

$ErrorActionPreference = "Stop"

$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$repoRoot = Split-Path -Parent $scriptDir

function Refresh-Env {
    $env:Path = ([Environment]::GetEnvironmentVariable("Path", "Machine") + ";" + [Environment]::GetEnvironmentVariable("Path", "User"))
    if (-not $env:JAVA_HOME) {
        $env:JAVA_HOME = [Environment]::GetEnvironmentVariable("JAVA_HOME", "User")
    }
    if (-not $env:ANDROID_HOME) {
        $env:ANDROID_HOME = [Environment]::GetEnvironmentVariable("ANDROID_HOME", "User")
    }
    if (-not $env:ANDROID_SDK_ROOT) {
        $env:ANDROID_SDK_ROOT = [Environment]::GetEnvironmentVariable("ANDROID_SDK_ROOT", "User")
    }
}

Refresh-Env

# Ensure toolchain is available
function Find-ApkSigner {
    param([string]$SdkRoot)
    if (-not $SdkRoot) { return "" }
    $btDir = Join-Path $SdkRoot "build-tools"
    if (-not (Test-Path $btDir)) { return "" }
    $cand = Get-ChildItem -Path $btDir -Directory -ErrorAction SilentlyContinue |
        Sort-Object Name -Descending |
        ForEach-Object { Join-Path $_.FullName "apksigner.bat" } |
        Where-Object { Test-Path $_ } |
        Select-Object -First 1
    if ($cand) { return $cand }
    return ""
}

$apksigner = Find-ApkSigner -SdkRoot $env:ANDROID_HOME
if (-not (Get-Command java -ErrorAction SilentlyContinue) -or -not $env:ANDROID_HOME -or -not $apksigner) {
    Write-Host "Missing build tools detected; running setup-env.ps1 ..." -ForegroundColor Yellow
    & (Join-Path $scriptDir "setup-env.ps1") -SkipPython
    Refresh-Env
    $apksigner = Find-ApkSigner -SdkRoot $env:ANDROID_HOME
}

Push-Location $repoRoot
try {
    $gradlew = Join-Path $repoRoot "gradlew.bat"
    if (-not (Test-Path $gradlew)) {
        throw "gradlew.bat not found at $gradlew"
    }

    $tasks = New-Object System.Collections.Generic.List[string]
    if ($Clean) { $tasks.Add("clean") }

    if ($Debug) {
        if (-not $SkipTests) {
            $tasks.Add("testDebugUnitTest")
        }
        $tasks.Add("assembleDebug")
    } else {
        # Check keystore availability before invoking Gradle
        $localProps = Join-Path $env:USERPROFILE ".xiaomitool-china\signing\keystore.properties"
        $hasEnvSigning = $env:ANDROID_KEYSTORE_PATH -and $env:ANDROID_KEYSTORE_PASSWORD -and $env:ANDROID_KEY_ALIAS -and $env:ANDROID_KEY_PASSWORD
        if (-not $hasEnvSigning -and -not (Test-Path $localProps)) {
            throw "Release keystore not found at '$localProps'. Run .\scripts\signing-init.ps1 (or restore backup) before building release."
        }
        if (-not $SkipTests) {
            $tasks.Add("lint")
            $tasks.Add("testDebugUnitTest")
        }
        $tasks.Add("assembleRelease")
    }

    Write-Host "==> Running Gradle tasks: $($tasks -join ' ')" -ForegroundColor Cyan
    & $gradlew @tasks --stacktrace
    if ($LASTEXITCODE -ne 0) {
        throw "Gradle build failed with exit code $LASTEXITCODE"
    }

    $distDir = Join-Path $repoRoot "dist"
    New-Item -ItemType Directory -Force -Path $distDir | Out-Null

    $prevEap = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    $shortSha = (& git rev-parse --short HEAD 2>$null)
    $gitCode = $LASTEXITCODE
    $ErrorActionPreference = $prevEap
    if ($gitCode -ne 0 -or -not $shortSha) { $shortSha = "nogit" }

    if ($Debug) {
        $srcApk = Join-Path $repoRoot "app\build\outputs\apk\debug\app-debug.apk"
        $outApk = Join-Path $distDir "xiaomitool-china-debug-$shortSha.apk"
    } else {
        $srcApk = Join-Path $repoRoot "app\build\outputs\apk\release\app-release.apk"
        $outApk = Join-Path $distDir "xiaomitool-china-release-$shortSha.apk"
    }

    if (-not (Test-Path $srcApk)) {
        throw "Expected APK not found at $srcApk"
    }

    Copy-Item -Path $srcApk -Destination $outApk -Force

    # Verify APK signature for release builds (same check as CI)
    if (-not $Debug) {
        Write-Host "`n==> Verifying APK signature with apksigner ..." -ForegroundColor Cyan
        $prevEap = $ErrorActionPreference
        $ErrorActionPreference = "Continue"
        $verifyOut = (& $apksigner verify --verbose --print-certs $outApk 2>&1 | Out-String)
        $verifyCode = $LASTEXITCODE
        $ErrorActionPreference = $prevEap
        if ($verifyCode -ne 0) {
            throw "apksigner verification failed:`n$verifyOut"
        }
        Write-Host $verifyOut

        $mActual = [regex]::Match($verifyOut, 'certificate SHA-256 digest:\s*([0-9a-fA-F]+)')
        if (-not $mActual.Success) {
            throw "Could not parse Signer #1 SHA-256 digest from apksigner output."
        }
        $actualCertSha256 = $mActual.Groups[1].Value.ToLowerInvariant()

        # Compare against expected SHA-256 from env or docs/SIGNING.md
        $expectedCertSha256 = $env:ANDROID_CERT_SHA256
        if (-not $expectedCertSha256) {
            $signingDoc = Join-Path $repoRoot "docs\SIGNING.md"
            if (Test-Path $signingDoc) {
                $docText = Get-Content $signingDoc -Raw
                $mDoc = [regex]::Match($docText, 'SHA-256 \(hex\):\*\*\s*`([0-9a-fA-F]{64})`')
                if ($mDoc.Success) {
                    $expectedCertSha256 = $mDoc.Groups[1].Value.ToLowerInvariant()
                }
            }
        }
        if ($expectedCertSha256) {
            $expectedNorm = $expectedCertSha256.Replace(":", "").Trim().ToLowerInvariant()
            if ($actualCertSha256 -ne $expectedNorm) {
                throw "APK signing certificate mismatch! Actual=$actualCertSha256 Expected=$expectedNorm"
            }
            Write-Host "[OK] Signing certificate SHA-256 matches expected fingerprint: $actualCertSha256" -ForegroundColor Green
        }
    }

    $apkHash = (Get-FileHash -Path $outApk -Algorithm SHA256).Hash.ToLowerInvariant()
    $shaFile = "$outApk.sha256"
    "$apkHash  $(Split-Path -Leaf $outApk)`n" | Out-File -FilePath $shaFile -Encoding ascii -NoNewline

    Write-Host "`nBuild output:" -ForegroundColor Green
    Write-Host "  APK     : $outApk"
    Write-Host "  SHA-256 : $apkHash"

    if ($Install) {
        $adbExe = Join-Path $env:ANDROID_HOME "platform-tools\adb.exe"
        if (-not (Test-Path $adbExe)) { $adbExe = "adb" }
        Write-Host "`n==> Installing APK via adb ..." -ForegroundColor Cyan
        & $adbExe install -r $outApk
        if ($LASTEXITCODE -ne 0) {
            throw "adb install failed with exit code $LASTEXITCODE"
        }
        Write-Host "[OK] Installed on device." -ForegroundColor Green
    }
} finally {
    Pop-Location
}
