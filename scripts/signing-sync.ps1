<#
.SYNOPSIS
    Syncs the local release keystore and signing metadata to GitHub Actions Secrets.
    Never prints passwords or secret values.
#>
[CmdletBinding()]
param(
    [string]$Repo = "intelgigabyte/xiaomitool-china"
)

$ErrorActionPreference = "Stop"
$env:Path = ([Environment]::GetEnvironmentVariable("Path", "Machine") + ";" + [Environment]::GetEnvironmentVariable("Path", "User"))

$signingDir = Join-Path $env:USERPROFILE ".xiaomitool-china\signing"
$keystorePath = Join-Path $signingDir "release.jks"
$propsPath = Join-Path $signingDir "keystore.properties"

if (-not (Test-Path $keystorePath) -or -not (Test-Path $propsPath)) {
    throw "Signing files not found in '$signingDir'. Run .\scripts\signing-init.ps1 first (or restore your backup)."
}

if (-not (Get-Command gh -ErrorAction SilentlyContinue)) {
    throw "gh CLI not found on PATH."
}
if (-not (Get-Command keytool -ErrorAction SilentlyContinue)) {
    throw "keytool not found on PATH."
}

$props = @{}
foreach ($line in Get-Content $propsPath) {
    if ($line -match '^\s*([^#=]+?)\s*=\s*(.+)$') {
        $props[$matches[1].Trim()] = $matches[2].Trim()
    }
}

$storePass = $props["storePassword"]
$keyAlias = $props["keyAlias"]
$keyPass = $props["keyPassword"]

if (-not $storePass -or -not $keyAlias -or -not $keyPass) {
    throw "keystore.properties is missing required keys (storePassword, keyAlias, keyPassword)."
}

$keytoolOut = & keytool -list -v -keystore $keystorePath -alias $keyAlias -storepass $storePass 2>&1 | Out-String
if ($LASTEXITCODE -ne 0) {
    throw "Failed to inspect keystore with keytool."
}
$m = [regex]::Match($keytoolOut, 'SHA256:\s*([0-9A-Fa-f:]+)')
if (-not $m.Success) {
    throw "Could not parse SHA256 fingerprint from keystore."
}
$sha256Clean = $m.Groups[1].Value.Replace(":", "").ToLowerInvariant()

$bytes = [System.IO.File]::ReadAllBytes($keystorePath)
$b64 = [Convert]::ToBase64String($bytes)

Write-Host "Syncing signing secrets to $Repo ..." -ForegroundColor Cyan

$b64 | & gh secret set ANDROID_KEYSTORE_BASE64 --repo $Repo
if ($LASTEXITCODE -ne 0) { throw "Failed to set ANDROID_KEYSTORE_BASE64" }

$storePass | & gh secret set ANDROID_KEYSTORE_PASSWORD --repo $Repo
if ($LASTEXITCODE -ne 0) { throw "Failed to set ANDROID_KEYSTORE_PASSWORD" }

$keyAlias | & gh secret set ANDROID_KEY_ALIAS --repo $Repo
if ($LASTEXITCODE -ne 0) { throw "Failed to set ANDROID_KEY_ALIAS" }

$keyPass | & gh secret set ANDROID_KEY_PASSWORD --repo $Repo
if ($LASTEXITCODE -ne 0) { throw "Failed to set ANDROID_KEY_PASSWORD" }

$sha256Clean | & gh secret set ANDROID_CERT_SHA256 --repo $Repo
if ($LASTEXITCODE -ne 0) { throw "Failed to set ANDROID_CERT_SHA256" }

Write-Host "All 5 signing secrets synced to $Repo successfully." -ForegroundColor Green
Write-Host "ANDROID_CERT_SHA256 = $sha256Clean" -ForegroundColor Green
& gh secret list --repo $Repo
