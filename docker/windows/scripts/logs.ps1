#Requires -Version 5.1
<#
  GBQlog - follow container logs
    .\scripts\logs.ps1                all services, last 200 lines, follow
    .\scripts\logs.ps1 backend        backend only
    .\scripts\logs.ps1 mysql 500      mysql, last 500 lines
#>
param(
    [string]$Service = '',
    [int]$Tail = 200
)

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot '_common.ps1')
$root = Split-Path -Parent $PSScriptRoot
Set-Location -Path $root

$Docker = Resolve-DockerCli
if (-not $Docker) { Write-Host 'docker CLI not found.' -ForegroundColor Red; exit 1 }

if ($Service) { & $Docker compose logs -f --tail=$Tail $Service }
else { & $Docker compose logs -f --tail=$Tail }
