#Requires -Version 5.1
<#
  GBQlog - build & start the full stack (mysql + backend + frontend)
  Run: powershell -ExecutionPolicy Bypass -File .\scripts\start.ps1
  Options: -SkipSync  -NoBuild  -Open
#>
param(
    [switch]$SkipSync,
    [switch]$NoBuild,
    [switch]$Open
)

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot '_common.ps1')
$root = Split-Path -Parent $PSScriptRoot
Set-Location -Path $root

function Line { param($t) Write-Host $t -ForegroundColor Cyan }
function Ok   { param($t) Write-Host ("  [OK]   " + $t) -ForegroundColor Green }
function Warn { param($t) Write-Host ("  [WARN] " + $t) -ForegroundColor Yellow }
function Bad  { param($t) Write-Host ("  [FAIL] " + $t) -ForegroundColor Red }

$port = 8088
$envFile = Join-Path $root '.env'
if (Test-Path $envFile) {
    $m = Select-String -Path $envFile -Pattern '^HTTP_PORT=(\d+)' | Select-Object -First 1
    if ($m) { $port = [int]$m.Matches[0].Groups[1].Value }
}

Line '=== 1. Docker engine ==='
$Docker = Resolve-DockerCli
if (-not $Docker) {
    Bad 'docker CLI not found. Install Docker Desktop: .\scripts\install-docker.ps1 (as Administrator)'
    exit 1
}
& $Docker info --format '{{.ServerVersion}}' 2>$null | Out-Null
if ($LASTEXITCODE -ne 0) {
    Warn 'engine not running, trying to start Docker Desktop...'
    if (Start-DockerDesktop) {
        if (-not (Wait-DockerEngine -Docker $Docker -TimeoutSec 120)) {
            Bad 'engine still not reachable.'
            Write-Host '  Please start Docker Desktop yourself from the Start menu and wait for "Engine running",' -ForegroundColor Yellow
            Write-Host '  then rerun this script. If it crashes right away, check that WSL2 is installed:' -ForegroundColor Yellow
            Write-Host '    powershell -ExecutionPolicy Bypass -File .\scripts\install-wsl.ps1' -ForegroundColor Yellow
            exit 1
        }
    } else {
        Bad 'Docker Desktop.exe not found. Install it: .\scripts\install-docker.ps1 (as Administrator)'
        exit 1
    }
}
$rootDir = & $Docker info --format '{{.DockerRootDir}}' 2>$null
Ok ('engine ready, data root: ' + $rootDir)

Line '=== 2. Sync source ==='
if ($SkipSync) {
    Warn 'skipped (-SkipSync)'
} else {
    & powershell -NoProfile -ExecutionPolicy Bypass -File (Join-Path $PSScriptRoot 'sync-source.ps1')
    if ($LASTEXITCODE -ne 0) { Bad 'source sync failed'; exit 1 }
}

Line '=== 3. Build images ==='
if ($NoBuild) {
    Warn 'skipped (-NoBuild)'
} else {
    & $Docker compose build
    if ($LASTEXITCODE -ne 0) { Bad 'image build failed'; exit 1 }
    Ok 'images built'
}

Line '=== 4. Start stack ==='
& $Docker compose up -d
if ($LASTEXITCODE -ne 0) { Bad 'compose up failed'; exit 1 }

Line '=== 5. Wait for HTTP ==='
$url = 'http://127.0.0.1:' + $port + '/'
$deadline = (Get-Date).AddSeconds(300)
$up = $false
while ((Get-Date) -lt $deadline) {
    try {
        $r = Invoke-WebRequest -Uri $url -UseBasicParsing -TimeoutSec 5
        if ($r.StatusCode -eq 200) { $up = $true; break }
    } catch { }
    Start-Sleep -Seconds 5
}

& $Docker compose ps
Write-Host ''
if ($up) {
    Ok ('GBQlog is up: ' + $url)
    Write-Host ('  open in browser: ' + $url) -ForegroundColor Green
    Write-Host '  admin account: see GBQLOG_ADMIN_USER / GBQLOG_ADMIN_PASSWORD in .env' -ForegroundColor DarkGray
    if ($Open) { Start-Process $url }
} else {
    Warn 'HTTP not ready within 300s. Check logs:'
    Write-Host '    powershell -ExecutionPolicy Bypass -File .\scripts\logs.ps1 backend'
}
