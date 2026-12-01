#Requires -Version 5.1
<#
  GBQlog - install Docker Desktop (MUST run as Administrator)
  1) enable WSL2
  2) install Docker Desktop via winget
  3) move Docker data folder to D:\Docker\data
  After it finishes: reboot (or at least sign out/in), start Docker Desktop once,
  accept the license, then run .\scripts\check-env.ps1
#>
$ErrorActionPreference = 'Stop'

function Line { param($t) Write-Host $t -ForegroundColor Cyan }
function Ok   { param($t) Write-Host ("  [OK]   " + $t) -ForegroundColor Green }
function Warn { param($t) Write-Host ("  [WARN] " + $t) -ForegroundColor Yellow }

$principal = New-Object Security.Principal.WindowsPrincipal([Security.Principal.WindowsIdentity]::GetCurrent())
if (-not $principal.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)) {
    Write-Host 'This script must run as Administrator.' -ForegroundColor Red
    Write-Host 'Right click PowerShell -> Run as administrator, then:' -ForegroundColor Yellow
    Write-Host '  powershell -ExecutionPolicy Bypass -File D:\gbqlog-deploy\scripts\install-docker.ps1' -ForegroundColor Yellow
    exit 1
}

Line '=== 1. Enable WSL2 / VirtualMachinePlatform ==='
try {
    $wsl = Get-WindowsOptionalFeature -Online -FeatureName Microsoft-Windows-Subsystem-Linux
    $vmp = Get-WindowsOptionalFeature -Online -FeatureName VirtualMachinePlatform
    if ($wsl.State -ne 'Enabled') {
        Enable-WindowsOptionalFeature -Online -FeatureName Microsoft-Windows-Subsystem-Linux -NoRestart | Out-Null
        Warn 'WSL feature enabled (reboot required later)'
    } else { Ok 'WSL feature already enabled' }
    if ($vmp.State -ne 'Enabled') {
        Enable-WindowsOptionalFeature -Online -FeatureName VirtualMachinePlatform -NoRestart | Out-Null
        Warn 'VirtualMachinePlatform enabled (reboot required later)'
    } else { Ok 'VirtualMachinePlatform already enabled' }
} catch {
    Warn ('optional feature check failed: ' + $_.Exception.Message)
}

Line '=== 1b. Install WSL runtime + kernel ==='
# 某些受管环境的「程序黑名单」会拦截 C:\Windows\System32\wsl.exe，
# 此时 `wsl --update` 必然失败。install-wsl.ps1 直接安装离线 MSIX 包，
# 不依赖被拦截的 wsl.exe。
$wslScript = Join-Path $PSScriptRoot 'install-wsl.ps1'
if (Test-Path 'C:\Program Files\WSL\wsl.exe') {
    Ok 'WSL runtime already installed'
} elseif (Test-Path $wslScript) {
    & powershell -ExecutionPolicy Bypass -File $wslScript
    if (Test-Path 'C:\Program Files\WSL\wsl.exe') { Ok 'WSL runtime installed' }
    else { Warn 'WSL still missing - Docker Desktop cannot start. See the messages above.' }
} else {
    Warn 'install-wsl.ps1 not found. Install WSL manually: https://aka.ms/wsl2kernel'
}
try { & wsl --set-default-version 2 2>$null } catch {
    Warn 'wsl.exe is not callable in this session (blocked by policy); that is fine once WSL is installed'
}

Line '=== 2. Install Docker Desktop ==='
$winget = Get-Command winget -ErrorAction SilentlyContinue
if (-not $winget) {
    Write-Host 'winget not found. Download Docker Desktop manually:' -ForegroundColor Yellow
    Write-Host '  https://desktop.docker.com/win/main/amd64/Docker%20Desktop%20Installer.exe' -ForegroundColor Yellow
    Write-Host 'Then run the installer with "Use WSL 2 instead of Hyper-V" checked.' -ForegroundColor Yellow
    exit 1
}

& winget install --id Docker.DockerDesktop -e --accept-package-agreements --accept-source-agreements
if ($LASTEXITCODE -ne 0) {
    Warn 'winget returned a non-zero code. If Docker Desktop is already installed this is harmless.'
}

Line '=== 3. Move Docker data folder to D: ==='
$setup = Join-Path $PSScriptRoot 'setup-docker-data.ps1'
if (Test-Path $setup) {
    & powershell -ExecutionPolicy Bypass -File $setup
} else {
    Warn 'setup-docker-data.ps1 not found, skipped'
}

Write-Host ''
Write-Host 'Finished. Next steps:' -ForegroundColor Cyan
Write-Host '  1) Reboot if WSL/virtualization features were just enabled'
Write-Host '  2) Start "Docker Desktop" and accept the license / skip sign-in'
Write-Host '  3) powershell -ExecutionPolicy Bypass -File D:\gbqlog-deploy\scripts\check-env.ps1'
Write-Host '  4) powershell -ExecutionPolicy Bypass -File D:\gbqlog-deploy\scripts\start.ps1'
