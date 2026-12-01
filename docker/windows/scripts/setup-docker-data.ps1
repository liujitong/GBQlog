#Requires -Version 5.1
<#
  GBQlog - move Docker Desktop data folder to drive D
  Target: D:\Docker\data  (images, containers, named volumes)

  The setting lives in %APPDATA%\Docker\settings-store.json -> "DataFolder".
  Run this BEFORE pulling images; existing data on C: is not moved automatically
  (use Settings -> Resources -> Advanced -> Disk image location for that).
#>
$ErrorActionPreference = 'Continue'
. (Join-Path $PSScriptRoot '_common.ps1')

function Line { param($t) Write-Host $t -ForegroundColor Cyan }
function Ok   { param($t) Write-Host ("  [OK]   " + $t) -ForegroundColor Green }
function Warn { param($t) Write-Host ("  [WARN] " + $t) -ForegroundColor Yellow }

$dataDir = 'D:\Docker\data'

Line '=== 1. Prepare data folder ==='
New-Item -ItemType Directory -Force -Path $dataDir | Out-Null
Ok $dataDir

Line '=== 2. Stop Docker Desktop ==='
$names = @('Docker Desktop', 'com.docker.backend', 'com.docker.build', 'com.docker.dev-envs', 'vpnkit')
$stopped = 0
foreach ($n in $names) {
    $p = Get-Process -Name $n -ErrorAction SilentlyContinue
    if ($p) { $p | Stop-Process -Force -ErrorAction SilentlyContinue; $stopped++ }
}
Start-Sleep -Seconds 3
Ok ("stopped " + $stopped + " process group(s)")

Line '=== 3. Patch Docker Desktop settings ==='
$settingsDir = Join-Path $env:APPDATA 'Docker'
New-Item -ItemType Directory -Force -Path $settingsDir | Out-Null

function Update-SettingsFile {
    param([string]$Path)
    $obj = @{}
    if (Test-Path $Path) {
        $raw = Get-Content -Path $Path -Raw -Encoding UTF8
        if ($raw -and $raw.Trim().Length -gt 0) {
            try {
                (ConvertFrom-Json $raw).PSObject.Properties | ForEach-Object { $obj[$_.Name] = $_.Value }
            } catch {
                Warn ("cannot parse " + $Path + ", writing a minimal config")
                $obj = @{}
            }
        }
    }
    $obj['DataFolder'] = $dataDir
    # Docker Desktop 4.30+ 的 WSL2 引擎不再看 DataFolder（它只用于老的 Hyper-V VM），
    # 真正决定镜像/容器磁盘位置的是 WslDataFolder。两个都写，兼容新旧版本。
    $obj['WslDataFolder'] = $dataDir
    if (-not $obj.ContainsKey('WslEngineEnabled')) { $obj['WslEngineEnabled'] = $true }
    if (-not $obj.ContainsKey('MemoryMiB')) { $obj['MemoryMiB'] = 4096 }
    if (-not $obj.ContainsKey('Cpus')) { $obj['Cpus'] = 2 }
    $obj['AutoStart'] = $false

    $json = $obj | ConvertTo-Json -Depth 30
    [System.IO.File]::WriteAllText($Path, $json, (New-Object System.Text.UTF8Encoding($false)))
    Ok ("patched " + $Path)
}

$store = Join-Path $settingsDir 'settings-store.json'
$legacy = Join-Path $settingsDir 'settings.json'
$patched = 0
if (Test-Path $store) { Update-SettingsFile -Path $store; $patched++ }
if (Test-Path $legacy) { Update-SettingsFile -Path $legacy; $patched++ }
if ($patched -eq 0) {
    Update-SettingsFile -Path $store
    Warn 'Docker Desktop had no settings file yet; a minimal one was created and will be merged on first launch.'
}

Line '=== 3b. Docker Hub mirror (needed to pull base images in CN) ==='
$daemonFile = Join-Path $env:USERPROFILE '.docker\daemon.json'
New-Item -ItemType Directory -Force -Path (Split-Path -Parent $daemonFile) | Out-Null
$mirrors = @(
    'https://docker.m.daocloud.io',
    'https://docker.1ms.run',
    'https://docker.xuanyuan.me',
    'https://hub.rat.dev'
)
$cfg = @{}
if (Test-Path $daemonFile) {
    $raw = Get-Content -Path $daemonFile -Raw -Encoding UTF8
    if ($raw -and $raw.Trim().Length -gt 0) {
        try { (ConvertFrom-Json $raw).PSObject.Properties | ForEach-Object { $cfg[$_.Name] = $_.Value } }
        catch { Warn 'daemon.json is not valid JSON, rewriting a minimal one'; $cfg = @{} }
    }
}
if (-not $cfg.ContainsKey('builder')) { $cfg['builder'] = @{ gc = @{ defaultKeepStorage = '20GB'; enabled = $true } } }
if (-not $cfg.ContainsKey('experimental')) { $cfg['experimental'] = $false }
$cfg['registry-mirrors'] = $mirrors
$json = $cfg | ConvertTo-Json -Depth 10
[System.IO.File]::WriteAllText($daemonFile, $json, (New-Object System.Text.UTF8Encoding($false)))
Ok ("registry mirrors written to " + $daemonFile)
Write-Host '         (restart Docker Desktop for the mirrors to take effect)' -ForegroundColor DarkGray

Line '=== 4. Detect existing data on C: ==='
$oldWsl = Join-Path $env:LOCALAPPDATA 'Docker\wsl'
if (Test-Path $oldWsl) {
    $sum = (Get-ChildItem -Path $oldWsl -Recurse -Force -ErrorAction SilentlyContinue | Measure-Object -Property Length -Sum).Sum
    if ($sum -gt 1GB) {
        $gb = [math]::Round($sum / 1GB, 1)
        Warn ("existing Docker data on C: is about " + $gb + " GB; DataFolder only affects NEW data.")
        Warn 'Move it: Settings -> Resources -> Advanced -> Disk image location -> D:\Docker\data'
    } else {
        Ok 'no significant Docker data on C:'
    }
} else {
    Ok 'no previous Docker data found (clean install, ideal)'
}

Line '=== 5. Start Docker Desktop and verify ==='
$Docker = Resolve-DockerCli
if (-not (Get-DockerDesktopExe)) {
    Warn 'Docker Desktop is not installed yet. Run install-docker.ps1 as Administrator first.'
    exit 0
}
Start-DockerDesktop | Out-Null
Write-Host '  waiting for engine (up to 240s)...' -ForegroundColor DarkGray

$ready = $false
if ($Docker) { $ready = Wait-DockerEngine -Docker $Docker -TimeoutSec 240 }

if ($ready) {
    $rootDir = & $Docker info --format '{{.DockerRootDir}}' 2>$null
    Ok ("engine ready, DockerRootDir = " + $rootDir + "  (WSL 内部路径，不代表宿主机位置)")

    # 宿主机上真正的磁盘文件：docker_data.vhdx
    $wanted = Join-Path $dataDir 'disk\docker_data.vhdx'
    $legacy = Join-Path $env:LOCALAPPDATA 'Docker\wsl\disk\docker_data.vhdx'
    if (Test-Path $wanted) {
        $gb = [math]::Round((Get-Item $wanted).Length / 1GB, 1)
        Ok ("disk image is on D:  " + $wanted + "  (" + $gb + " GB)")
    } elseif (Test-Path $legacy) {
        $gb = [math]::Round((Get-Item $legacy).Length / 1GB, 1)
        Warn ("disk image is still on C: (" + $gb + " GB) -> " + $legacy)
        Warn 'Docker Desktop 4.30+ ignores DataFolder for the WSL engine and does NOT move existing data.'
        Warn 'Move it with the GUI (it migrates, keeps containers/images):'
        Warn '  Docker Desktop -> Settings -> Resources -> Advanced -> Disk image location -> D:\Docker\data -> Apply & restart'
    } else {
        Warn 'disk image not found yet; start Docker Desktop once, then run this script again.'
    }
} else {
    Warn 'engine not ready yet.'
    Warn 'If Docker Desktop shows a license dialog, accept it, wait for "Engine running", then run check-env.ps1.'
}
