<#
.SYNOPSIS
    Creates the release signing keystore (once only) outside the repository and syncs it to GitHub Secrets.
    Safe to re-run: refuses to overwrite an existing keystore or replace existing GitHub Secrets.
#>
[CmdletBinding()]
param(
    [string]$Repo = "intelgigabyte/xiaomitool-china",
    [switch]$SkipSync
)

$ErrorActionPreference = "Stop"

# Refresh PATH so keytool and gh are available in the current session
$env:Path = ([Environment]::GetEnvironmentVariable("Path", "Machine") + ";" + [Environment]::GetEnvironmentVariable("Path", "User"))

$signingDir = Join-Path $env:USERPROFILE ".xiaomitool-china\signing"
$keystorePath = Join-Path $signingDir "release.jks"
$propsPath = Join-Path $signingDir "keystore.properties"
$keyAlias = "xiaomitool"

$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$repoRoot = Split-Path -Parent $scriptDir
$signingDocPath = Join-Path $repoRoot "docs\SIGNING.md"

function New-StrongPassword {
    param([int]$Length = 32)
    $chars = "abcdefghijkmnopqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789-_"
    $bytes = New-Object byte[] $Length
    $rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    $rng.GetBytes($bytes)
    $rng.Dispose()
    $sb = New-Object System.Text.StringBuilder
    foreach ($b in $bytes) {
        [void]$sb.Append($chars[$b % $chars.Length])
    }
    return $sb.ToString()
}

function Get-CertSha256 {
    param(
        [string]$Keystore,
        [string]$Alias,
        [string]$StorePass
    )
    $out = & keytool -list -v -keystore $Keystore -alias $Alias -storepass $StorePass 2>&1 | Out-String
    if ($LASTEXITCODE -ne 0) {
        throw "keytool -list failed: $out"
    }
    $m = [regex]::Match($out, 'SHA256:\s*([0-9A-Fa-f:]+)')
    if (-not $m.Success) {
        throw "Could not parse SHA256 fingerprint from keytool output."
    }
    return $m.Groups[1].Value.ToUpperInvariant()
}

if (-not (Get-Command keytool -ErrorAction SilentlyContinue)) {
    throw "keytool not found on PATH. Run .\scripts\setup-env.ps1 first."
}

$localExists = (Test-Path $keystorePath) -and (Test-Path $propsPath)

if (-not $localExists) {
    # Safety check: if GitHub already has ANDROID_KEYSTORE_BASE64, DO NOT generate a new mismatched key!
    if (Get-Command gh -ErrorAction SilentlyContinue) {
        $existingSecrets = & gh secret list --repo $Repo 2>&1 | Out-String
        if ($LASTEXITCODE -eq 0 -and $existingSecrets -match "ANDROID_KEYSTORE_BASE64") {
            throw @"
SAFETY STOP: Local keystore not found at '$keystorePath', but repository '$Repo' ALREADY has ANDROID_KEYSTORE_BASE64 configured!
Do NOT generate a new key (that would break APK update compatibility).
Please restore your backed-up signing folder into '$signingDir' (release.jks + keystore.properties).
"@
        }
    }

    Write-Host "Creating new PKCS12 release keystore at $keystorePath ..." -ForegroundColor Cyan
    New-Item -ItemType Directory -Force -Path $signingDir | Out-Null

    $storePass = New-StrongPassword -Length 32
    $keyPass = $storePass  # PKCS12 requires storepass == keypass on JDK 17

    & keytool -genkeypair `
        -v `
        -keystore $keystorePath `
        -storetype PKCS12 `
        -alias $keyAlias `
        -keyalg RSA `
        -keysize 4096 `
        -validity 10950 `
        -storepass $storePass `
        -keypass $keyPass `
        -dname "CN=XiaomiTool China, OU=Android, O=intelgigabyte, L=Unknown, ST=Unknown, C=VN"
    if ($LASTEXITCODE -ne 0) {
        throw "keytool -genkeypair failed with exit code $LASTEXITCODE"
    }

    $escapedPath = $keystorePath.Replace("\", "\\")
    $propsContent = @(
        "storeFile=$escapedPath"
        "storePassword=$storePass"
        "keyAlias=$keyAlias"
        "keyPassword=$keyPass"
    ) -join "`n"
    [System.IO.File]::WriteAllText($propsPath, $propsContent + "`n", (New-Object System.Text.UTF8Encoding($false)))
    Write-Host "Keystore and keystore.properties created outside repo at $signingDir" -ForegroundColor Green
} else {
    Write-Host "Existing keystore found at $keystorePath; reusing it." -ForegroundColor Yellow
}

# Read properties to extract fingerprint
$props = @{}
foreach ($line in Get-Content $propsPath) {
    if ($line -match '^\s*([^#=]+?)\s*=\s*(.+)$') {
        $props[$matches[1].Trim()] = $matches[2].Trim()
    }
}

$sha256Colon = Get-CertSha256 -Keystore $keystorePath -Alias $props["keyAlias"] -StorePass $props["storePassword"]
$sha256Clean = $sha256Colon.Replace(":", "").ToLowerInvariant()

Write-Host "`nRelease Signing Certificate SHA-256:" -ForegroundColor Green
Write-Host "  Colon format : $sha256Colon"
Write-Host "  Hex format   : $sha256Clean"

# Write docs/SIGNING.md (fingerprint ONLY, never passwords!)
New-Item -ItemType Directory -Force -Path (Split-Path -Parent $signingDocPath) | Out-Null
$aliasVal = $props["keyAlias"]
$docTemplate = @'
# APK Signing & Certificate Verification

Local builds and GitHub Actions CI builds **must** use the exact same release signing certificate so users can upgrade APKs seamlessly without uninstalling.

## Release Certificate Fingerprint

- **Keystore type:** PKCS12 (RSA 4096-bit, 30-year validity)
- **Key alias:** `__KEY_ALIAS__`
- **SHA-256 (colon):** `__SHA256_COLON__`
- **SHA-256 (hex):** `__SHA256_CLEAN__`
- **Signing schemes:** APK Signature Scheme v2 + v3

> **Never commit** `release.jks`, `keystore.properties`, or any passwords to Git.

## Local Setup

The signing files live **outside** the repository at:
- `%USERPROFILE%\.xiaomitool-china\signing\release.jks`
- `%USERPROFILE%\.xiaomitool-china\signing\keystore.properties`

### First-time setup (already done for this repo)
```powershell
.\scripts\signing-init.ps1
```

### Restoring on a new machine
GitHub Secrets are write-only and cannot be exported back. Copy your backed-up `release.jks` and `keystore.properties` into `%USERPROFILE%\.xiaomitool-china\signing\`. Running `signing-init.ps1` on a new machine without restoring the backup will safely stop if GitHub Secrets already exist.

## GitHub Actions Secrets

Synced automatically via `.\scripts\signing-sync.ps1`:
- `ANDROID_KEYSTORE_BASE64` — Base64-encoded `release.jks`
- `ANDROID_KEYSTORE_PASSWORD` — Keystore password
- `ANDROID_KEY_ALIAS` — Key alias (`__KEY_ALIAS__`)
- `ANDROID_KEY_PASSWORD` — Key password
- `ANDROID_CERT_SHA256` — Expected SHA-256 hex digest (`__SHA256_CLEAN__`) verified by `apksigner` after every release build

## Verification Command

```powershell
apksigner verify --verbose --print-certs dist\xiaomitool-china-release.apk
```
'@
$docContent = $docTemplate.
    Replace("__KEY_ALIAS__", $aliasVal).
    Replace("__SHA256_COLON__", $sha256Colon).
    Replace("__SHA256_CLEAN__", $sha256Clean)
[System.IO.File]::WriteAllText($signingDocPath, $docContent, (New-Object System.Text.UTF8Encoding($false)))
Write-Host "Updated $signingDocPath" -ForegroundColor Cyan

Write-Host "`n[IMPORTANT BACKUP REMINDER]" -ForegroundColor Yellow
Write-Host "Back up '$signingDir' (release.jks and keystore.properties) to a password manager or encrypted USB drive." -ForegroundColor Yellow
Write-Host "If you lose this keystore, you will NEVER be able to ship updates to existing installations." -ForegroundColor Yellow

if (-not $SkipSync) {
    $syncScript = Join-Path $scriptDir "signing-sync.ps1"
    if (Test-Path $syncScript) {
        & $syncScript -Repo $Repo
    }
}
