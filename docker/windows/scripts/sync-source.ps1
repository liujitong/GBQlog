#Requires -Version 5.1
<#
  GBQlog - sync project source from the development folder to D:\gbqlog-deploy\src
  The source path is read from config\source-path.txt (UTF-8) so this script
  itself stays ASCII-only and safe under any console code page.

  Usage:
    powershell -ExecutionPolicy Bypass -File .\scripts\sync-source.ps1
    powershell -ExecutionPolicy Bypass -File .\scripts\sync-source.ps1 -Source "E:\path\to\gbqlog"
#>
param([string]$Source = '')

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot

function Line { param($t) Write-Host $t -ForegroundColor Cyan }
function Ok   { param($t) Write-Host ("  [OK]   " + $t) -ForegroundColor Green }
function Bad  { param($t) Write-Host ("  [FAIL] " + $t) -ForegroundColor Red }

if (-not $Source) {
    $cfg = Join-Path $root 'config\source-path.txt'
    if (Test-Path $cfg) {
        $Source = (Get-Content -Path $cfg -Encoding UTF8 | Select-Object -First 1)
        if ($Source) { $Source = $Source.Trim() }
    }
}

# fallback: when the bundle lives inside the repository (docker\windows\...), use the repo root
if (-not $Source) {
    $candidates = @((Split-Path -Parent $root), (Split-Path -Parent (Split-Path -Parent $root)))
    foreach ($c in $candidates) {
        if ($c -and (Test-Path (Join-Path $c 'backend\pom.xml'))) { $Source = $c; break }
    }
}

if (-not $Source) { Bad 'source path not configured (config\source-path.txt)'; exit 1 }
if (-not (Test-Path $Source)) { Bad ('source path not found: ' + $Source); exit 1 }

Line ('=== sync from: ' + $Source)
$destBackend = Join-Path $root 'src\backend'
$destFrontend = Join-Path $root 'src\frontend'
New-Item -ItemType Directory -Force -Path $destBackend | Out-Null
New-Item -ItemType Directory -Force -Path $destFrontend | Out-Null

# /MIR  : mirror (delete files removed in source)
# /XD   : exclude heavy / machine-specific folders
$common = @('/MIR', '/NFL', '/NDL', '/NJH', '/NJS', '/NP', '/R:2', '/W:2')

Line '=== backend'
& robocopy (Join-Path $Source 'backend') $destBackend @common /XD target data logs .git .idea
if ($LASTEXITCODE -ge 8) { Bad ('robocopy backend failed with code ' + $LASTEXITCODE); exit 1 }
Ok 'backend synced'

Line '=== frontend'
& robocopy (Join-Path $Source 'frontend') $destFrontend @common /XD node_modules dist .vite .git
if ($LASTEXITCODE -ge 8) { Bad ('robocopy frontend failed with code ' + $LASTEXITCODE); exit 1 }
Ok 'frontend synced'

Line '=== verify'
foreach ($f in @('src\backend\pom.xml', 'src\backend\Dockerfile', 'src\frontend\package.json', 'src\frontend\Dockerfile')) {
    $p = Join-Path $root $f
    if (Test-Path $p) { Ok $f } else { Bad ($f + ' missing') }
}

Write-Host ''
Write-Host 'Source sync finished.' -ForegroundColor Cyan
