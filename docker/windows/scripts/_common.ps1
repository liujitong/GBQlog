#Requires -Version 5.1
<#
  GBQlog - shared helpers, dot-source from other scripts:
      . (Join-Path $PSScriptRoot '_common.ps1')

  Docker Desktop installs the CLI to a fixed folder but the machine PATH only
  refreshes for NEW processes. Freshly installed Docker therefore often is not
  resolvable by name in the current session, so we look it up explicitly.
#>

function Resolve-DockerCli {
    $cmd = Get-Command docker -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }

    $candidates = @()
    if ($env:ProgramFiles) { $candidates += (Join-Path $env:ProgramFiles 'Docker\Docker\resources\bin\docker.exe') }
    if (${env:ProgramFiles(x86)}) { $candidates += (Join-Path ${env:ProgramFiles(x86)} 'Docker\Docker\resources\bin\docker.exe') }
    if ($env:LOCALAPPDATA) { $candidates += (Join-Path $env:LOCALAPPDATA 'Docker\Docker\resources\bin\docker.exe') }

    foreach ($p in $candidates) {
        if ($p -and (Test-Path $p)) { return $p }
    }
    return $null
}

function Get-DockerDesktopExe {
    $candidates = @()
    if ($env:ProgramFiles) { $candidates += (Join-Path $env:ProgramFiles 'Docker\Docker\Docker Desktop.exe') }
    if ($env:LOCALAPPDATA) { $candidates += (Join-Path $env:LOCALAPPDATA 'Docker\Docker Desktop.exe') }
    foreach ($p in $candidates) {
        if ($p -and (Test-Path $p)) { return $p }
    }
    return $null
}

function Wait-DockerEngine {
    param(
        [Parameter(Mandatory = $true)][string]$Docker,
        [int]$TimeoutSec = 240
    )
    $deadline = (Get-Date).AddSeconds($TimeoutSec)
    while ((Get-Date) -lt $deadline) {
        & $Docker info --format '{{.ServerVersion}}' 2>$null | Out-Null
        if ($LASTEXITCODE -eq 0) { return $true }
        Start-Sleep -Seconds 6
    }
    return $false
}

function Start-DockerDesktop {
    $exe = Get-DockerDesktopExe
    if (-not $exe) { return $false }
    Start-Process -FilePath $exe | Out-Null
    return $true
}
