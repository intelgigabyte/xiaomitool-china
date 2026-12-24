<#
.SYNOPSIS
    Idempotent Windows environment setup for XiaomiTool China.
    Installs Git, GitHub CLI, Temurin JDK 17, Android SDK cmdline-tools & packages, and Python 3.12.
    Safe to re-run; compatible with Windows PowerShell 5.1.
#>
[CmdletBinding()]
param(
    [switch]$SkipPython
)

$ErrorActionPreference = "Stop"
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12

function Write-Step {
    param([string]$Message)
    Write-Host "`n==> $Message" -ForegroundColor Cyan
}

function Download-File {
    param(
        [string]$Url,
        [string]$OutFile
    )
    $curlExe = Get-Command curl.exe -ErrorAction SilentlyContinue
    if ($curlExe) {
        & $curlExe.Source -fSL --retry 5 --retry-delay 2 -o $OutFile $Url
        if ($LASTEXITCODE -eq 0 -and (Test-Path $OutFile)) {
            return
        }
        Write-Warning "curl.exe failed with exit code $LASTEXITCODE; falling back to Invoke-WebRequest."
    }
    $ProgressPreference = 'SilentlyContinue'
    Invoke-WebRequest -Uri $Url -OutFile $OutFile -UseBasicParsing
}

function Refresh-SessionPath {
    $machinePath = [Environment]::GetEnvironmentVariable("Path", "Machine")
    $userPath = [Environment]::GetEnvironmentVariable("Path", "User")
    $parts = @()
    if ($machinePath) { $parts += $machinePath.Split(';') }
    if ($userPath) { $parts += $userPath.Split(';') }
    $dedup = New-Object System.Collections.Generic.List[string]
    $seen = @{}
    foreach ($p in $parts) {
        $trimmed = $p.Trim()
        if ($trimmed -and -not $seen.ContainsKey($trimmed.ToLowerInvariant())) {
            $seen[$trimmed.ToLowerInvariant()] = $true
            $dedup.Add($trimmed)
        }
    }
    $env:Path = ($dedup -join ';')
}

function Add-ToUserPath {
    param([string]$Dir)
    if (-not $Dir -or -not (Test-Path $Dir)) { return }
    $current = [Environment]::GetEnvironmentVariable("Path", "User")
    $entries = @()
    if ($current) { $entries = $current.Split(';') | Where-Object { $_.Trim() -ne '' } }
    $exists = $false
    foreach ($e in $entries) {
        if ($e.Trim().TrimEnd('\').ToLowerInvariant() -eq $Dir.Trim().TrimEnd('\').ToLowerInvariant()) {
            $exists = $true
            break
        }
    }
    if (-not $exists) {
        $newPath = if ($entries.Count -gt 0) { ($entries -join ';') + ';' + $Dir } else { $Dir }
        [Environment]::SetEnvironmentVariable("Path", $newPath, "User")
    }
    Refresh-SessionPath
}

function Test-RealPython {
    $cmd = Get-Command python -ErrorAction SilentlyContinue
    if (-not $cmd) { return $false }
    if ($cmd.Source -like "*WindowsApps*") { return $false }
    try {
        $ver = & $cmd.Source --version 2>&1
        if ($LASTEXITCODE -eq 0 -and $ver -match "Python 3\.") { return $true }
    } catch {}
    return $false
}

function Install-WithWinget {
    param(
        [string]$PackageId,
        [string]$DisplayName
    )
    $winget = Get-Command winget -ErrorAction SilentlyContinue
    if (-not $winget) {
        return $false
    }
    Write-Host "Installing $DisplayName via winget ($PackageId)..."
    & winget install --id $PackageId -e --silent --accept-package-agreements --accept-source-agreements
    $code = $LASTEXITCODE
    if ($code -eq 0 -or $code -eq -1978335189) {
        Refresh-SessionPath
        return $true
    }
    Write-Warning "winget install for $PackageId exited with code $code"
    return $false
}

function Find-Java17Home {
    if ($env:JAVA_HOME -and (Test-Path (Join-Path $env:JAVA_HOME "bin\java.exe"))) {
        $prevEap = $ErrorActionPreference
        $ErrorActionPreference = "Continue"
        $v = (& (Join-Path $env:JAVA_HOME "bin\java.exe") -version 2>&1 | Out-String)
        $ErrorActionPreference = $prevEap
        if ($v -match '"17\.') { return $env:JAVA_HOME }
    }
    $searchRoots = @(
        "C:\Program Files\Eclipse Adoptium",
        "C:\Program Files\Java",
        "C:\Program Files\Microsoft",
        "$env:LOCALAPPDATA\Programs\Eclipse Adoptium"
    )
    foreach ($root in $searchRoots) {
        if (Test-Path $root) {
            $dirs = Get-ChildItem -Path $root -Directory -ErrorAction SilentlyContinue |
                Where-Object { $_.Name -like "*17*" } |
                Sort-Object Name -Descending
            foreach ($d in $dirs) {
                if (Test-Path (Join-Path $d.FullName "bin\java.exe")) {
                    return $d.FullName
                }
            }
        }
    }
    $javaCmd = Get-Command java -ErrorAction SilentlyContinue
    if ($javaCmd) {
        $prevEap = $ErrorActionPreference
        $ErrorActionPreference = "Continue"
        $v = (& $javaCmd.Source -version 2>&1 | Out-String)
        $ErrorActionPreference = $prevEap
        if ($v -match '"17\.') {
            return Split-Path (Split-Path $javaCmd.Source -Parent) -Parent
        }
    }
    return $null
}

# 1. Git
Write-Step "Checking Git"
Refresh-SessionPath
if (-not (Get-Command git -ErrorAction SilentlyContinue)) {
    $ok = Install-WithWinget -PackageId "Git.Git" -DisplayName "Git"
    if (-not $ok -or -not (Get-Command git -ErrorAction SilentlyContinue)) {
        if (Test-Path "C:\Program Files\Git\cmd\git.exe") {
            Add-ToUserPath "C:\Program Files\Git\cmd"
        } else {
            throw "Failed to install Git. Please install Git manually."
        }
    }
}
Write-Host "Git: $(& git --version)"

# 2. GitHub CLI
Write-Step "Checking GitHub CLI (gh)"
if (-not (Get-Command gh -ErrorAction SilentlyContinue)) {
    $ok = Install-WithWinget -PackageId "GitHub.cli" -DisplayName "GitHub CLI"
    if (-not $ok -or -not (Get-Command gh -ErrorAction SilentlyContinue)) {
        if (Test-Path "C:\Program Files\GitHub CLI\gh.exe") {
            Add-ToUserPath "C:\Program Files\GitHub CLI"
        } else {
            throw "Failed to install GitHub CLI."
        }
    }
}
Write-Host "gh: $((& gh --version | Select-Object -First 1))"

# 3. JDK 17 (Temurin)
Write-Step "Checking JDK 17 (Temurin)"
$javaHome = Find-Java17Home
if (-not $javaHome) {
    $ok = Install-WithWinget -PackageId "EclipseAdoptium.Temurin.17.JDK" -DisplayName "Temurin JDK 17"
    $javaHome = Find-Java17Home
    if (-not $javaHome) {
        Write-Host "Downloading Temurin JDK 17 zip directly from Adoptium API..."
        $jdkDir = Join-Path $env:LOCALAPPDATA "Programs\Eclipse Adoptium"
        New-Item -ItemType Directory -Force -Path $jdkDir | Out-Null
        $zipPath = Join-Path $env:TEMP "temurin17.zip"
        $apiUrl = "https://api.adoptium.net/v3/binary/latest/17/ga/windows/x64/jdk/hotspot/normal/eclipse?project=jdk"
        Download-File -Url $apiUrl -OutFile $zipPath
        Expand-Archive -Path $zipPath -DestinationPath $jdkDir -Force
        Remove-Item $zipPath -Force -ErrorAction SilentlyContinue
        $javaHome = Find-Java17Home
    }
}
if (-not $javaHome) {
    throw "JDK 17 installation failed."
}
[Environment]::SetEnvironmentVariable("JAVA_HOME", $javaHome, "User")
$env:JAVA_HOME = $javaHome
Add-ToUserPath (Join-Path $javaHome "bin")
Write-Host "JAVA_HOME=$javaHome"
$prevEap = $ErrorActionPreference
$ErrorActionPreference = "Continue"
& (Join-Path $javaHome "bin\java.exe") -version 2>&1 | ForEach-Object { Write-Host $_ }
$ErrorActionPreference = $prevEap

# 4. Python 3.12 (optional helper)
if (-not $SkipPython) {
    Write-Step "Checking Python 3"
    if (-not (Test-RealPython)) {
        $pyCandidates = @(
            "$env:LOCALAPPDATA\Programs\Python\Python312",
            "C:\Program Files\Python312"
        )
        $foundPy = $false
        foreach ($cand in $pyCandidates) {
            if (Test-Path (Join-Path $cand "python.exe")) {
                Add-ToUserPath $cand
                Add-ToUserPath (Join-Path $cand "Scripts")
                $foundPy = $true
                break
            }
        }
        if (-not $foundPy) {
            $ok = Install-WithWinget -PackageId "Python.Python.3.12" -DisplayName "Python 3.12"
            foreach ($cand in $pyCandidates) {
                if (Test-Path (Join-Path $cand "python.exe")) {
                    Add-ToUserPath $cand
                    Add-ToUserPath (Join-Path $cand "Scripts")
                    break
                }
            }
        }
    }
    if (Test-RealPython) {
        Write-Host "Python: $(& python --version)"
    } else {
        Write-Warning "Python 3 not found on PATH (non-fatal if not immediately needed)."
    }
}

# 5. Android SDK cmdline-tools
Write-Step "Checking Android SDK command-line tools"
$androidSdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { Join-Path $env:LOCALAPPDATA "Android\Sdk" }
$cmdlineLatest = Join-Path $androidSdk "cmdline-tools\latest"
$sdkManagerBat = Join-Path $cmdlineLatest "bin\sdkmanager.bat"

if (-not (Test-Path $sdkManagerBat)) {
    Write-Host "Discovering latest Android command-line tools URL..."
    $downloadUrl = $null
    try {
        $ProgressPreference = 'SilentlyContinue'
        $page = Invoke-WebRequest -Uri "https://developer.android.com/studio" -UseBasicParsing
        $match = [regex]::Match($page.Content, 'https://dl\.google\.com/android/repository/commandlinetools-win-\d+_latest\.zip')
        if ($match.Success) {
            $downloadUrl = $match.Value
        }
    } catch {
        Write-Warning "Could not query developer.android.com/studio; using fallback URL."
    }
    if (-not $downloadUrl) {
        $downloadUrl = "https://dl.google.com/android/repository/commandlinetools-win-11076708_latest.zip"
    }
    Write-Host "Downloading $downloadUrl ..."
    $zipPath = Join-Path $env:TEMP "android-cmdline-tools.zip"
    $extractTmp = Join-Path $env:TEMP ("android-cmdline-extract-" + [Guid]::NewGuid().ToString("N"))
    Download-File -Url $downloadUrl -OutFile $zipPath
    Expand-Archive -Path $zipPath -DestinationPath $extractTmp -Force
    New-Item -ItemType Directory -Force -Path (Join-Path $androidSdk "cmdline-tools") | Out-Null
    if (Test-Path $cmdlineLatest) {
        Remove-Item $cmdlineLatest -Recurse -Force
    }
    $inner = Join-Path $extractTmp "cmdline-tools"
    if (Test-Path $inner) {
        Move-Item -Path $inner -Destination $cmdlineLatest
    } else {
        Move-Item -Path $extractTmp -Destination $cmdlineLatest
    }
    Remove-Item $zipPath -Force -ErrorAction SilentlyContinue
    Remove-Item $extractTmp -Recurse -Force -ErrorAction SilentlyContinue
}

if (-not (Test-Path $sdkManagerBat)) {
    throw "sdkmanager.bat not found at $sdkManagerBat after installation."
}

[Environment]::SetEnvironmentVariable("ANDROID_HOME", $androidSdk, "User")
[Environment]::SetEnvironmentVariable("ANDROID_SDK_ROOT", $androidSdk, "User")
$env:ANDROID_HOME = $androidSdk
$env:ANDROID_SDK_ROOT = $androidSdk
Add-ToUserPath (Join-Path $cmdlineLatest "bin")

Write-Host "sdkmanager version: $(& $sdkManagerBat --version)"

# 6. Accept licenses & install SDK packages
Write-Step "Accepting Android SDK licenses and installing packages"
$yesInput = (1..100 | ForEach-Object { "y" }) -join "`n"
$yesInput | & $sdkManagerBat --sdk_root="$androidSdk" --licenses | Out-Null

$packages = @(
    "platform-tools",
    "platforms;android-35",
    "build-tools;35.0.0"
)
Write-Host "Installing: $($packages -join ', ')"
$yesInput | & $sdkManagerBat --sdk_root="$androidSdk" $packages
if ($LASTEXITCODE -ne 0) {
    throw "sdkmanager package installation failed with exit code $LASTEXITCODE"
}

Add-ToUserPath (Join-Path $androidSdk "platform-tools")
Add-ToUserPath (Join-Path $androidSdk "build-tools\35.0.0")
Refresh-SessionPath

# 7. Final verification
Write-Step "Verifying installed toolchain"
$checks = @(
    @{ Name = "git"; Cmd = { & git --version } },
    @{ Name = "gh"; Cmd = { & gh --version | Select-Object -First 1 } },
    @{ Name = "java"; Cmd = { $p = $ErrorActionPreference; $ErrorActionPreference = "Continue"; $r = (& java -version 2>&1 | Select-Object -First 1); $ErrorActionPreference = $p; "$r" } },
    @{ Name = "keytool"; Cmd = { if (Get-Command keytool -ErrorAction SilentlyContinue) { "OK ($((Get-Command keytool).Source))" } else { throw "missing" } } },
    @{ Name = "sdkmanager"; Cmd = { & $sdkManagerBat --version } },
    @{ Name = "adb"; Cmd = { & (Join-Path $androidSdk "platform-tools\adb.exe") version | Select-Object -First 1 } },
    @{ Name = "apksigner"; Cmd = { & (Join-Path $androidSdk "build-tools\35.0.0\apksigner.bat") --version } }
)

foreach ($c in $checks) {
    $out = & $c.Cmd
    Write-Host ("  [OK] {0,-12}: {1}" -f $c.Name, ($out -join " ")) -ForegroundColor Green
}

Write-Host "`nEnvironment setup complete." -ForegroundColor Green
