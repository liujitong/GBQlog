#Requires -Version 5.1
<#
  GBQlog - environment check
  Verifies Docker CLI/engine, data root location and port availability.
  Run: powershell -ExecutionPolicy Bypass -File .\scripts\check-env.ps1
#>
$ErrorActionPreference = 'Continue'
. (Join-Path $PSScriptRoot '_common.ps1')
$root = Split-Path -Parent $PSScriptRoot

function Line { param($t) Write-Host $t -ForegroundColor Cyan }
function Ok   { param($t) Write-Host ("  [OK]   " + $t) -ForegroundColor Green }
function Warn { param($t) Write-Host ("  [WARN] " + $t) -ForegroundColor Yellow }
function Bad  { param($t) Write-Host ("  [FAIL] " + $t) -ForegroundColor Red }

Line '=== 1. Docker CLI ==='
$Docker = Resolve-DockerCli
if ($Docker) {
    Ok ("docker: " + $Docker)
    & $Docker --version
    & $Docker compose version
} else {
    Bad 'docker CLI not found. Install Docker Desktop: .\scripts\install-docker.ps1 (as Administrator)'
}

Line '=== 1b. WSL2 prerequisites (required by the Docker Linux engine) ==='
$wslStore = 'C:\Program Files\WSL\wsl.exe'
$wslSys = 'C:\Windows\System32\wsl.exe'
$kernel = 'C:\Windows\System32\lxss\tools\kernel'
if (Test-Path $wslStore) { Ok ('WSL package installed: ' + $wslStore) }
elseif (Test-Path $kernel) { Ok 'WSL2 kernel present (msi install)' }
else {
    Bad 'WSL2 kernel / WSL package NOT installed - the Docker engine cannot start without it.'
    Write-Host '         Fix (Administrator PowerShell):' -ForegroundColor Yellow
    Write-Host '           winget install --id Microsoft.WSL -e' -ForegroundColor Yellow
    Write-Host '         or run: .\scripts\install-docker.ps1' -ForegroundColor Yellow
}
if (Test-Path $wslSys) {
    Ok 'wsl.exe present in System32'
    Write-Host '         If the Docker engine log says "wsl.exe: Access is denied", wsl.exe is blocked' -ForegroundColor DarkGray
    Write-Host '         for this session. Start Docker Desktop from your own desktop instead of a' -ForegroundColor DarkGray
    Write-Host '         restricted shell, or allow wsl.exe in the security policy.' -ForegroundColor DarkGray
} else { Warn 'C:\Windows\System32\wsl.exe not found' }

Line '=== 2. Docker engine ==='
if ($Docker) {
    $ver = & $Docker info --format '{{.ServerVersion}}' 2>$null
    if ($LASTEXITCODE -eq 0 -and $ver) {
        Ok ("engine running, server version " + $ver)
        $rootDir = & $Docker info --format '{{.DockerRootDir}}' 2>$null
        Ok ("data root: " + $rootDir)
        if ($rootDir -like 'D:*') { Ok 'data root is on drive D (as expected)' }
        else { Warn 'data root is NOT on drive D. Run .\scripts\setup-docker-data.ps1 to move it.' }
    } else {
        Bad 'engine not reachable. Open Docker Desktop and wait until it shows "Engine running".'
    }
}

Line '=== 3. Ports ==='
$port = 8088
$envFile = Join-Path $root '.env'
if (Test-Path $envFile) {
    $m = Select-String -Path $envFile -Pattern '^HTTP_PORT=(\d+)' | Select-Object -First 1
    if ($m) { $port = [int]$m.Matches[0].Groups[1].Value }
}
Ok ("web port configured: " + $port)
$inUse = Get-NetTCPConnection -State Listen -LocalPort $port -ErrorAction SilentlyContinue
if ($inUse) { Warn ("port " + $port + " is already in use by PID " + ($inUse.OwningProcess -join ',')) }
else { Ok ("port " + $port + " is free") }

Line '=== 4. Disk space ==='
Get-PSDrive -PSProvider FileSystem | Where-Object { $_.Name -in @('C', 'D') } | ForEach-Object {
    $free = [math]::Round($_.Free / 1GB, 1)
    $total = [math]::Round(($_.Used + $_.Free) / 1GB, 1)
    Write-Host ("  " + $_.Name + ": " + $free + " GB free / " + $total + " GB")
}

Line '=== 5. Deployment folder ==='
Write-Host ("  " + $root)
if (Test-Path (Join-Path $root 'src\backend\pom.xml')) { Ok 'source synced (src\backend, src\frontend)' }
else { Warn 'source not synced yet. Run .\scripts\sync-source.ps1 before building.' }

Line '=== 6. Environment file ==='
if (Test-Path $envFile) { Ok '.env present' } else { Bad '.env missing' }

Write-Host ''
Write-Host 'Done.' -ForegroundColor Cyan
