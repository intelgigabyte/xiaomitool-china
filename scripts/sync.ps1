<#
.SYNOPSIS
    Daily Git & GitHub Actions sync helper (fetch, pull --rebase, optional commit, push, CI status).
.EXAMPLE
    .\scripts\sync.ps1
    .\scripts\sync.ps1 -Message "feat(adb): add wireless pairing via mDNS" -Watch
#>
[CmdletBinding()]
param(
    [string]$Message,
    [switch]$Watch
)

$ErrorActionPreference = "Stop"
$env:Path = ([Environment]::GetEnvironmentVariable("Path", "Machine") + ";" + [Environment]::GetEnvironmentVariable("Path", "User"))

$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$repoRoot = Split-Path -Parent $scriptDir

Push-Location $repoRoot
try {
    Write-Host "==> Fetching remote updates..." -ForegroundColor Cyan
    & git fetch --all --prune
    if ($LASTEXITCODE -ne 0) { throw "git fetch failed" }

    $upstream = & git rev-parse --abbrev-ref --symbolic-full-name '@{u}' 2>$null
    if ($LASTEXITCODE -eq 0 -and $upstream) {
        Write-Host "==> Rebasing onto $upstream ..." -ForegroundColor Cyan
        & git pull --rebase
        if ($LASTEXITCODE -ne 0) { throw "git pull --rebase failed" }
    }

    Write-Host "`n==> Working tree status:" -ForegroundColor Cyan
    & git status -sb

    if ($Message) {
        Write-Host "`n==> Staging and committing changes..." -ForegroundColor Cyan
        & git add -A
        & git commit -m $Message
        if ($LASTEXITCODE -ne 0) { throw "git commit failed" }

        $branch = & git rev-parse --abbrev-ref HEAD
        Write-Host "==> Pushing branch '$branch' to origin..." -ForegroundColor Cyan
        & git push -u origin $branch
        if ($LASTEXITCODE -ne 0) { throw "git push failed" }
    }

    if (Get-Command gh -ErrorAction SilentlyContinue) {
        Write-Host "`n==> Latest GitHub Actions runs:" -ForegroundColor Cyan
        & gh run list --limit 5
        if ($Watch) {
            Start-Sleep -Seconds 3
            $runId = (& gh run list --limit 1 --json databaseId --jq '.[0].databaseId')
            if ($runId) {
                Write-Host "==> Watching run $runId ..." -ForegroundColor Cyan
                & gh run watch $runId --exit-status
            }
        }
    }
} finally {
    Pop-Location
}
