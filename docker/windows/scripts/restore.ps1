#Requires -Version 5.1
<#
  GBQlog - restore a backup produced by backup.ps1
    .\scripts\restore.ps1 -File .\backup\gbqlog-20261018-120000.zip
#>
param(
    [Parameter(Mandatory = $true)][string]$File
)

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot '_common.ps1')
$root = Split-Path -Parent $PSScriptRoot
Set-Location -Path $root

$Docker = Resolve-DockerCli
if (-not $Docker) { Write-Host 'docker CLI not found.' -ForegroundColor Red; exit 1 }

if (-not (Test-Path $File)) { Write-Host ('file not found: ' + $File) -ForegroundColor Red; exit 1 }

$work = Join-Path $env:TEMP ('gbqlog-restore-' + (Get-Date -Format 'HHmmss'))
New-Item -ItemType Directory -Force -Path $work | Out-Null

$sql = $File
if ($File.ToLower().EndsWith('.zip')) {
    Expand-Archive -Path $File -DestinationPath $work -Force
    $found = Get-ChildItem -Path $work -Filter '*.sql' | Select-Object -First 1
    if (-not $found) { Write-Host 'no .sql inside the zip' -ForegroundColor Red; exit 1 }
    $sql = $found.FullName
}

Write-Host 'WARNING: this overwrites the current gbqlog database.' -ForegroundColor Yellow
$ans = Read-Host 'Type YES to continue'
if ($ans -ne 'YES') { Write-Host 'cancelled'; exit 0 }

Write-Host 'stopping backend...' -ForegroundColor Cyan
& $Docker compose stop backend

Write-Host 'copying dump into container...' -ForegroundColor Cyan
& $Docker cp $sql 'gbqlog-mysql:/tmp/restore.sql'

Write-Host 'importing...' -ForegroundColor Cyan
& $Docker exec gbqlog-mysql sh -c 'exec mysql -uroot -p"$MYSQL_ROOT_PASSWORD" gbqlog < /tmp/restore.sql'
$code = $LASTEXITCODE
& $Docker exec gbqlog-mysql rm -f /tmp/restore.sql | Out-Null

Write-Host 'starting backend...' -ForegroundColor Cyan
& $Docker compose start backend

if ($code -eq 0) { Write-Host 'restore finished.' -ForegroundColor Green }
else { Write-Host ('import failed with code ' + $code) -ForegroundColor Red }
