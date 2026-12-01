#Requires -Version 5.1
<#
  GBQlog - install the WSL2 runtime that the Docker Linux engine depends on.

  Why a separate script: on locked-down machines `wsl.exe` may be blocked by a
  program blacklist, so `wsl --update` can never succeed. This script installs
  the MSIX package directly (offline bundle preferred), which needs no wsl.exe.

  Usage (Administrator PowerShell):
    powershell -ExecutionPolicy Bypass -File D:\gbqlog-deploy\scripts\install-wsl.ps1
  Options:
    -Bundle <path>   use a specific .msixbundle (default: .\installer\*.msixbundle)
    -Online          download from the internet instead of using a local bundle
#>
[CmdletBinding()]
param(
    [string]$Bundle,
    [switch]$Online
)
$ErrorActionPreference = 'Stop'

function Line { param($t) Write-Host $t -ForegroundColor Cyan }
function Ok   { param($t) Write-Host ("  [OK]   " + $t) -ForegroundColor Green }
function Warn { param($t) Write-Host ("  [WARN] " + $t) -ForegroundColor Yellow }
function Bad  { param($t) Write-Host ("  [FAIL] " + $t) -ForegroundColor Red }

$root = Split-Path -Parent $PSScriptRoot
$storeExe = 'C:\Program Files\WSL\wsl.exe'
$kernelFile = 'C:\Windows\System32\lxss\tools\kernel'

$principal = New-Object Security.Principal.WindowsPrincipal([Security.Principal.WindowsIdentity]::GetCurrent())
$isAdmin = $principal.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)

Line '=== 1. Current state ==='
if (Test-Path $storeExe) { Ok ('WSL package already installed: ' + $storeExe); $done = $true }
elseif (Test-Path $kernelFile) { Ok 'WSL2 kernel already present (legacy msi install)'; $done = $true }
else { Warn 'WSL2 runtime is missing - installing'; $done = $false }

if ($done) {
    Line '=== 2. Virtual machine features ==='
    foreach ($f in @('Microsoft-Windows-Subsystem-Linux', 'VirtualMachinePlatform')) {
        try {
            $s = (Get-WindowsOptionalFeature -Online -FeatureName $f).State
            if ($s -eq 'Enabled') { Ok ($f + ' = Enabled') }
            else { Warn ($f + ' = ' + $s + ' (needs enabling + reboot)') }
        } catch { Warn ('cannot query ' + $f) }
    }
    Write-Host ''
    Write-Host 'Nothing to do. Next: start Docker Desktop, then run check-env.ps1' -ForegroundColor Cyan
    exit 0
}

Line '=== 2. Locate the MSIX bundle ==='
if (-not $Bundle) {
    $cand = Get-ChildItem -Path (Join-Path $root 'installer') -Filter '*.msixbundle' -ErrorAction SilentlyContinue |
            Sort-Object Length -Descending | Select-Object -First 1
    if ($cand) { $Bundle = $cand.FullName }
}
if (-not $Bundle) {
    if (-not $Online) {
        Bad 'no .msixbundle found in .\installer and -Online was not given.'
        Write-Host '  Either download it into .\installer, or rerun with -Online.' -ForegroundColor Yellow
        Write-Host '  URL: https://github.com/microsoft/WSL/releases' -ForegroundColor Yellow
        exit 1
    }
    $tmp = Join-Path $env:TEMP 'Microsoft.WSL.msixbundle'
    $url = 'https://gh-proxy.com/https://github.com/microsoft/WSL/releases/download/2.7.13/Microsoft.WSL_2.7.13.0_x64_ARM64.msixbundle'
    Write-Host ('  downloading ' + $url) -ForegroundColor DarkGray
    try {
        $ProgressPreference = 'SilentlyContinue'
        Invoke-WebRequest -Uri $url -OutFile $tmp -UseBasicParsing -TimeoutSec 900
        Ok ('downloaded ' + [math]::Round((Get-Item $tmp).Length / 1MB, 1) + ' MB')
        $Bundle = $tmp
    } catch {
        Bad ('download failed: ' + $_.Exception.Message)
        Write-Host '  Download it manually and rerun with -Bundle <path>' -ForegroundColor Yellow
        exit 1
    }
}
if (-not (Test-Path $Bundle)) { Bad ('bundle not found: ' + $Bundle); exit 1 }
$mb = [math]::Round((Get-Item $Bundle).Length / 1MB, 1)
Ok ($Bundle + '  (' + $mb + ' MB)')
if ($mb -lt 50) { Bad 'file looks truncated (expected > 100 MB). Re-download it.'; exit 1 }

Line '=== 3. Install the package (AppX) ==='
try {
    Add-AppxPackage -Path $Bundle -ForceApplicationShutdown -ErrorAction Stop
    Ok 'Add-AppxPackage finished'
} catch {
    Warn ('Add-AppxPackage failed: ' + $_.Exception.Message)
    if (-not $isAdmin) { Warn 'run this script as Administrator and retry' }
}

# The AppX package alone is not enough for Docker Desktop: it looks for the
# system-wide runtime under C:\Program Files\WSL. The bundle ships wsl.msi for
# exactly that, so extract it and install it silently.
Line '=== 3b. System-wide runtime -> C:\Program Files\WSL ==='
if (Test-Path $storeExe) {
    Ok 'already installed'
} else {
    $pkg = Get-AppxPackage -Name 'MicrosoftCorporationII.WindowsSubsystemForLinux' -ErrorAction SilentlyContinue
    $innerMsi = $null
    if ($pkg -and $pkg.InstallLocation) {
        $cand = Join-Path $pkg.InstallLocation 'wsl.msi'
        if (Test-Path $cand) { $innerMsi = $cand }
    }
    if (-not $innerMsi) {
        # fall back to unpacking the bundle we just downloaded
        $tmpDir = Join-Path $env:TEMP ('wslunpack_' + [guid]::NewGuid().ToString('N').Substring(0, 8))
        try {
            Expand-Archive -Path $Bundle -DestinationPath $tmpDir -Force -ErrorAction Stop
            $found = Get-ChildItem -Path $tmpDir -Recurse -Filter 'wsl.msi' -ErrorAction SilentlyContinue |
                     Sort-Object Length -Descending | Select-Object -First 1
            if ($found) { $innerMsi = $found.FullName }
        } catch { Warn ('cannot unpack bundle: ' + $_.Exception.Message) }
    }

    if ($innerMsi) {
        Ok ('installing ' + $innerMsi)
        $mylog = Join-Path $env:TEMP 'gbqlog-wsl-msi.log'
        & msiexec.exe /i $innerMsi /qn /norestart /l*v $mylog
        $deadline = (Get-Date).AddMinutes(6)
        while ((Get-Process msiexec -ErrorAction SilentlyContinue) -and (Get-Date) -lt $deadline) { Start-Sleep -Seconds 3 }
        if (Test-Path $storeExe) { Ok 'runtime installed' }
        else {
            Bad ('msi install did not produce ' + $storeExe)
            Write-Host ('  see log: ' + $mylog) -ForegroundColor Yellow
        }
    } else {
        Warn 'wsl.msi not found inside the package; relying on the AppX runtime only'
    }
}

Line '=== 4. Verify ==='
if (Test-Path $storeExe) {
    Ok ('WSL runtime installed: ' + $storeExe)
    $kernelFile2 = 'C:\Program Files\WSL\tools\kernel'
    if (Test-Path $kernelFile2) { Ok 'WSL2 kernel present' } else { Warn 'kernel not found under Program Files\WSL\tools' }
} elseif (Test-Path $kernelFile) {
    Ok 'WSL2 kernel installed (legacy path)'
} else {
    Bad 'WSL runtime still missing.'
    Write-Host '  Try: Settings -> Apps -> Optional features -> "More Windows features"' -ForegroundColor Yellow
    Write-Host '       -> tick "Virtual Machine Platform" and "Windows Subsystem for Linux", reboot,' -ForegroundColor Yellow
    Write-Host '       then run this script again.' -ForegroundColor Yellow
    exit 2
}

foreach ($f in @('Microsoft-Windows-Subsystem-Linux', 'VirtualMachinePlatform')) {
    try {
        $s = (Get-WindowsOptionalFeature -Online -FeatureName $f).State
        if ($s -eq 'Enabled') { Ok ($f + ' = Enabled') } else { Warn ($f + ' = ' + $s + ' (enable it and reboot)') }
    } catch { }
}

Write-Host ''
Write-Host 'Finished. Reboot if any feature was just enabled, then start Docker Desktop.' -ForegroundColor Cyan
