<#
.SYNOPSIS
    Starts Kafka, Redis and Postgres for local development with Podman.

.DESCRIPTION
    Starts the Podman machine if needed, then each helper service. Safe to run again:
    running containers are left alone and stopped ones are restarted, keeping their data.
    Uses the same images, ports and settings as docker-compose.yml; keep the two in step.

    Override a host port if another project already uses it, e.g.
        $env:POSTGRES_PORT = 5433; .\scripts\dev-up.ps1

.EXAMPLE
    .\scripts\dev-up.ps1
#>
[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\podman-common.ps1"

$kafkaPort = if ($env:KAFKA_PORT) { $env:KAFKA_PORT } else { '9092' }
$redisPort = if ($env:REDIS_PORT) { $env:REDIS_PORT } else { '6379' }
$postgresPort = if ($env:POSTGRES_PORT) { $env:POSTGRES_PORT } else { '5432' }

# An empty argument for native commands: Windows PowerShell 5.1 drops '' so it needs '""';
# PowerShell 7.3+ passes '' as-is and would pass '""' as two literal quote characters.
$emptyArg = if ($PSVersionTable.PSVersion -ge [version]'7.3') { '' } else { '""' }

$services = @(
    @{
        Name  = 'td-kafka'
        Ready = @('/opt/kafka/bin/kafka-broker-api-versions.sh', '--bootstrap-server', 'localhost:9092')
        Run   = @(
            '-p', "127.0.0.1:${kafkaPort}:9092",
            '-v', 'td-kafka-data:/var/lib/kafka/data',
            '-e', 'KAFKA_NODE_ID=1',
            '-e', 'KAFKA_PROCESS_ROLES=broker,controller',
            '-e', 'KAFKA_LISTENERS=PLAINTEXT://:9092,CONTROLLER://:9093',
            '-e', "KAFKA_ADVERTISED_LISTENERS=PLAINTEXT://localhost:$kafkaPort",
            '-e', 'KAFKA_CONTROLLER_LISTENER_NAMES=CONTROLLER',
            '-e', 'KAFKA_LISTENER_SECURITY_PROTOCOL_MAP=CONTROLLER:PLAINTEXT,PLAINTEXT:PLAINTEXT',
            '-e', 'KAFKA_CONTROLLER_QUORUM_VOTERS=1@localhost:9093',
            '-e', 'KAFKA_OFFSETS_TOPIC_REPLICATION_FACTOR=1',
            '-e', 'KAFKA_TRANSACTION_STATE_LOG_REPLICATION_FACTOR=1',
            '-e', 'KAFKA_TRANSACTION_STATE_LOG_MIN_ISR=1',
            '-e', 'KAFKA_GROUP_INITIAL_REBALANCE_DELAY_MS=0',
            '-e', 'KAFKA_HEAP_OPTS=-Xms256m -Xmx512m',
            # The image writes to /tmp by default; keep data in the volume instead
            '-e', 'KAFKA_LOG_DIRS=/var/lib/kafka/data',
            'docker.io/apache/kafka:4.4.0'
        )
    },
    @{
        Name  = 'td-redis'
        Ready = @('redis-cli', 'ping')
        Run   = @(
            '-p', "127.0.0.1:${redisPort}:6379",
            'docker.io/library/redis:8.12',
            # Latest prices only; nothing worth persisting to disk.
            'redis-server', '--save', $emptyArg, '--appendonly', 'no'
        )
    },
    @{
        Name  = 'td-postgres'
        Ready = @('pg_isready', '-U', 'trading', '-d', 'trading')
        Run   = @(
            '-p', "127.0.0.1:${postgresPort}:5432",
            '-v', 'td-postgres-data:/var/lib/postgresql',
            '-e', 'POSTGRES_DB=trading',
            '-e', 'POSTGRES_USER=trading',
            '-e', 'POSTGRES_PASSWORD=trading',
            'docker.io/library/postgres:18'
        )
    }
)

Start-PodmanMachine

foreach ($svc in $services) {
    $state = Get-ContainerState $svc.Name
    switch ($state) {
        'running' { Write-Host "$($svc.Name): already running" }
        $null {
            Write-Host "$($svc.Name): creating"
            Invoke-Podman (@('run', '-d', '--name', $svc.Name) + $svc.Run) | Out-Null
        }
        default {
            Write-Host "$($svc.Name): starting (was $state)"
            Invoke-Podman @('start', $svc.Name) | Out-Null
        }
    }
}

foreach ($svc in $services) {
    Wait-ContainerReady -Name $svc.Name -Command $svc.Ready
}

Write-Host ''
Write-Host "Ready. Kafka localhost:$kafkaPort, Redis localhost:$redisPort, Postgres localhost:$postgresPort (trading/trading)."
