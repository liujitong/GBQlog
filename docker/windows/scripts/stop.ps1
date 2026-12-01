#Requires -Version 5.1
<#
  GBQlog - stop / remove containers
    .\scripts\stop.ps1            stop only (data kept)
    .\scripts\stop.ps1 -Down      remove containers + network (volumes kept)
    .\scripts\stop.ps1 -Purge     DANGER: also delete the database volume
#>
param(
    [switch]$Down,
    [switch]$Purge
)

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot '_common.ps1')
$root = Split-Path -Parent $PSScriptRoot
Set-Location -Path $root

$Docker = Resolve-DockerCli
if (-not $Docker) { Write-Host 'docker CLI not found.' -ForegroundColor Red; exit 1 }

if ($Purge) {
    Write-Host 'WARNING: this deletes the gbqlog-mysql-data volume (all QSO records).' -ForegroundColor Red
    $ans = Read-Host 'Type YES to continue'
    if ($ans -ne 'YES') { Write-Host 'cancelled'; exit 0 }
    & $Docker compose down -v
} elseif ($Down) {
    & $Docker compose down
} else {
    & $Docker compose stop
}

Write-Host ''
& $Docker compose ps
Write-Host 'done.' -ForegroundColor Green
