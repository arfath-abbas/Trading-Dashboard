<#
.SYNOPSIS
    Stops the local Kafka, Redis and Postgres containers started by dev-up.ps1.

.DESCRIPTION
    Containers are stopped, not removed, so Postgres and Kafka keep their data.
    Use -StopMachine to also stop the Podman machine and free its memory.

.EXAMPLE
    .\scripts\dev-down.ps1
.EXAMPLE
    .\scripts\dev-down.ps1 -StopMachine
#>
[CmdletBinding()]
param(
    [switch] $StopMachine
)

$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\podman-common.ps1"

if (-not (Test-PodmanMachineRunning)) {
    Write-Host 'Podman machine is not running; nothing to stop.'
    return
}

foreach ($name in @('td-kafka', 'td-redis', 'td-postgres')) {
    if ((Get-ContainerState $name) -eq 'running') {
        Write-Host "${name}: stopping"
        Invoke-Podman @('stop', $name) | Out-Null
    } else {
        Write-Host "${name}: not running"
    }
}

if ($StopMachine) {
    Write-Host 'Stopping Podman machine'
    Invoke-Podman @('machine', 'stop') | Out-Null
}
