# Shared helpers for dev-up.ps1 and dev-down.ps1. Not meant to be run directly.
#
# Each helper sets $ErrorActionPreference = 'Continue' locally: in Windows PowerShell 5.1,
# anything a native command writes to stderr becomes an error record, which would stop the
# script under 'Stop' even when we only want to check the exit code.

function Get-PodmanPath {
    $cmd = Get-Command podman -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }
    $default = Join-Path $env:LOCALAPPDATA 'Programs\Podman\podman.exe'
    if (Test-Path $default) { return $default }
    throw 'Podman not found. Install it or add it to PATH.'
}

$script:Podman = Get-PodmanPath

function Invoke-Podman {
    param([string[]] $Arguments)
    $ErrorActionPreference = 'Continue'
    $output = & $script:Podman @Arguments 2>&1 | ForEach-Object { "$_" }
    if ($LASTEXITCODE -ne 0) {
        throw "podman $($Arguments -join ' ') failed:`n$($output -join "`n")"
    }
    return $output
}

function Test-PodmanMachineRunning {
    $ErrorActionPreference = 'Continue'
    $json = & $script:Podman machine list --format json 2>$null
    if ($LASTEXITCODE -ne 0 -or -not $json) { return $false }
    $machines = ($json -join "`n") | ConvertFrom-Json
    return [bool]($machines | Where-Object { $_.Running })
}

function Start-PodmanMachine {
    if (Test-PodmanMachineRunning) { return }
    Write-Host 'Starting Podman machine...'
    Invoke-Podman @('machine', 'start') | Out-Null
}

function Get-ContainerState {
    param([string] $Name)
    $ErrorActionPreference = 'Continue'
    $state = & $script:Podman container inspect --format '{{.State.Status}}' $Name 2>$null
    if ($LASTEXITCODE -ne 0 -or -not $state) { return $null }
    return ("$($state | Select-Object -First 1)").Trim()
}

function Wait-ContainerReady {
    param(
        [string] $Name,
        [string[]] $Command,
        [int] $TimeoutSeconds = 120
    )
    $ErrorActionPreference = 'Continue'
    $deadline = (Get-Date).AddSeconds($TimeoutSeconds)
    while ((Get-Date) -lt $deadline) {
        & $script:Podman exec $Name @Command *> $null
        if ($LASTEXITCODE -eq 0) {
            Write-Host "${Name}: ready"
            return
        }
        Start-Sleep -Seconds 2
    }
    throw "${Name} was not ready after $TimeoutSeconds seconds. Check: podman logs $Name"
}
