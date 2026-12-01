#Requires -Version 5.1
<#
  GBQlog - run the whole stack directly on Windows, without Docker.

  Use this when Docker Desktop cannot start (e.g. wsl.exe blocked by policy)
  but you still want to open the UI and click through the features.

  What it does:
    1. backend  -> java -jar target\gbqlog-server.jar  (dev profile, H2 file db, port 8080)
    2. frontend -> vite preview of dist\               (port 8088, proxies /api -> 8080)

  Usage:
    powershell -ExecutionPolicy Bypass -File D:\gbqlog-deploy\scripts\run-local.ps1
    ... -SkipBuild     reuse existing jar / dist
    ... -Stop          stop both processes
#>
param(
    [switch]$SkipBuild,
    [switch]$Stop
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$srcRoot = Join-Path $root 'src'
$backend = Join-Path $srcRoot 'backend'
$frontend = Join-Path $srcRoot 'frontend'
$pidFile = Join-Path $root 'local-run.pid'

function Line { param($t) Write-Host $t -ForegroundColor Cyan }
function Ok   { param($t) Write-Host ("  [OK]   " + $t) -ForegroundColor Green }
function Warn { param($t) Write-Host ("  [WARN] " + $t) -ForegroundColor Yellow }
function Bad  { param($t) Write-Host ("  [FAIL] " + $t) -ForegroundColor Red }

function Stop-Local {
    if (-not (Test-Path $pidFile)) { Warn 'no pid file, nothing to stop'; return }
    Get-Content $pidFile | ForEach-Object {
        $id = $_.Trim()
        if ($id) {
            $p = Get-Process -Id $id -ErrorAction SilentlyContinue
            if ($p) { $p | Stop-Process -Force -ErrorAction SilentlyContinue; Ok ("stopped " + $p.ProcessName + " (pid " + $id + ")") }
        }
    }
    Remove-Item $pidFile -Force -ErrorAction SilentlyContinue
}

if ($Stop) { Line '=== Stop local run ==='; Stop-Local; exit 0 }

Line '=== 1. Toolchain ==='
$javaHomes = @(
    $env:JAVA_HOME,
    'D:\Java\jdk-21.0.11',
    'C:\Program Files\Java\jdk-21',
    'C:\Program Files\Eclipse Adoptium\jdk-21*'
) | Where-Object { $_ }
$java = $null
foreach ($h in $javaHomes) {
    $cand = Get-ChildItem -Path (Join-Path $h 'bin\java.exe') -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($cand) { $java = $cand.FullName; break }
}
if (-not $java) {
    $cmd = Get-Command java -ErrorAction SilentlyContinue
    if ($cmd) { $java = $cmd.Source }
}
if (-not $java) { Bad 'java not found. Install JDK 21+ and set JAVA_HOME.'; exit 1 }
Ok ('java: ' + $java)

$node = (Get-Command node -ErrorAction SilentlyContinue).Source
if (-not $node) { Bad 'node not found. Install Node.js 20+.'; exit 1 }
Ok ('node: ' + $node)

if (-not (Test-Path $backend)) {
    Bad ('source not synced: ' + $backend)
    Write-Host '  Run .\scripts\sync-source.ps1 first.' -ForegroundColor Yellow
    exit 1
}

if (-not $SkipBuild) {
    Line '=== 2. Build backend (mvn package) ==='
    Push-Location $backend
    & mvn -q -DskipTests package
    $code = $LASTEXITCODE
    Pop-Location
    if ($code -ne 0) { Bad 'maven build failed'; exit 1 }
    Ok 'jar built'

    Line '=== 3. Build frontend (vite build) ==='
    Push-Location $frontend
    if (-not (Test-Path 'node_modules')) { & npm install }
    & npm run build
    $code = $LASTEXITCODE
    Pop-Location
    if ($code -ne 0) { Bad 'frontend build failed'; exit 1 }
    Ok 'dist built'
} else {
    Warn 'build skipped (-SkipBuild)'
}

$jar = Get-ChildItem -Path (Join-Path $backend 'target\*.jar') -ErrorAction SilentlyContinue |
       Where-Object { $_.Name -notlike '*sources*' } | Select-Object -First 1
if (-not $jar) { Bad 'jar not found, run without -SkipBuild'; exit 1 }

Line '=== 4. Start backend (dev profile, H2, 8080) ==='
$bak = Start-Process -FilePath $java `
    -ArgumentList '-jar', $jar.FullName, '--spring.profiles.active=dev', '--server.port=8080' `
    -WorkingDirectory $backend -WindowStyle Hidden -PassThru
Ok ('backend pid ' + $bak.Id)

$deadline = (Get-Date).AddSeconds(120)
$ready = $false
while ((Get-Date) -lt $deadline) {
    try {
        $r = Invoke-WebRequest -Uri 'http://127.0.0.1:8080/actuator/health' -UseBasicParsing -TimeoutSec 3
        if ($r.StatusCode -eq 200) { $ready = $true; break }
    } catch { }
    Start-Sleep -Seconds 2
}
if (-not $ready) { Bad 'backend did not become healthy in 120s'; exit 1 }
Ok 'backend healthy'

Line '=== 5. Start frontend preview (8088) ==='
$fe = Start-Process -FilePath 'cmd.exe' `
    -ArgumentList '/c', 'npx vite preview --port 8088 --strictPort --host 127.0.0.1' `
    -WorkingDirectory $frontend -WindowStyle Hidden -PassThru
Ok ('frontend pid ' + $fe.Id)

"$($bak.Id)`n$($fe.Id)" | Set-Content -Path $pidFile -Encoding ASCII

Line '=== 6. Wait for UI ==='
$url = 'http://127.0.0.1:8088/'
$deadline = (Get-Date).AddSeconds(90)
$up = $false
while ((Get-Date) -lt $deadline) {
    try {
        $r = Invoke-WebRequest -Uri $url -UseBasicParsing -TimeoutSec 3
        if ($r.StatusCode -eq 200) { $up = $true; break }
    } catch { }
    Start-Sleep -Seconds 2
}

Write-Host ''
if ($up) {
    Ok ('GBQlog is running: ' + $url)
    Write-Host '  login: admin / admin123  (dev profile default)' -ForegroundColor Green
    Write-Host '  stop : .\scripts\run-local.ps1 -Stop' -ForegroundColor DarkGray
    Start-Process $url
} else {
    Warn 'UI not reachable yet; give it a few more seconds and open the URL manually.'
    Write-Host ('  ' + $url) -ForegroundColor Yellow
}
