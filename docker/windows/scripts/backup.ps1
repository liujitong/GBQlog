#Requires -Version 5.1
<#
  GBQlog - database backup (logical dump -> zip)
    .\scripts\backup.ps1            dump + zip into .\backup
    .\scripts\backup.ps1 -Keep 30   rotate: delete zips older than 30 days

  Output: D:\gbqlog-deploy\backup\gbqlog-<timestamp>.zip
#>
param([int]$Keep = 30)

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot '_common.ps1')
$root = Split-Path -Parent $PSScriptRoot
Set-Location -Path $root

$Docker = Resolve-DockerCli
if (-not $Docker) { Write-Host 'docker CLI not found.' -ForegroundColor Red; exit 1 }

$backupDir = Join-Path $root 'backup'
New-Item -ItemType Directory -Force -Path $backupDir | Out-Null

$running = & $Docker ps --filter 'name=gbqlog-mysql' --format '{{.Names}}' 2>$null
if (-not $running) {
    Write-Host 'gbqlog-mysql container is not running.' -ForegroundColor Red
    exit 1
}

$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$inner = '/tmp/gbqlog-' + $stamp + '.sql'
$sqlFile = Join-Path $backupDir ('gbqlog-' + $stamp + '.sql')
$zipFile = Join-Path $backupDir ('gbqlog-' + $stamp + '.zip')

Write-Host ('dumping database -> ' + $inner) -ForegroundColor Cyan
& $Docker exec gbqlog-mysql sh -c ('mysqldump -uroot -p"$MYSQL_ROOT_PASSWORD" --single-transaction --routines --triggers --default-character-set=utf8mb4 gbqlog > ' + $inner)
if ($LASTEXITCODE -ne 0) { Write-Host 'mysqldump failed' -ForegroundColor Red; exit 1 }

& $Docker cp ('gbqlog-mysql:' + $inner) $sqlFile
& $Docker exec gbqlog-mysql rm -f $inner | Out-Null

$mb = [math]::Round((Get-Item $sqlFile).Length / 1MB, 2)
Write-Host ('dump size: ' + $mb + ' MB') -ForegroundColor Green

Compress-Archive -Path $sqlFile -DestinationPath $zipFile -Force
Remove-Item $sqlFile -Force
Write-Host ('backup saved: ' + $zipFile) -ForegroundColor Green

if ($Keep -gt 0) {
    $limit = (Get-Date).AddDays(-$Keep)
    Get-ChildItem -Path $backupDir -Filter 'gbqlog-*.zip' |
        Where-Object { $_.LastWriteTime -lt $limit } |
        ForEach-Object {
            Remove-Item $_.FullName -Force
            Write-Host ('removed old backup: ' + $_.Name) -ForegroundColor DarkGray
        }
}
