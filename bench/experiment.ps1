param(
    [string]$Name = "run",
    [int]$SchedBatch = 10,
    [int]$SchedPollMs = 5000,
    [int]$WorkerPollMs = 500,
    [int]$Threads = 2,
    [int]$DbPool = 10,
    [int]$Jobs = 300,
    [double]$Rate = 0
)

$env:COMPOSE_PROFILES = "cluster"
$env:SCHED_BATCH = $SchedBatch
$env:SCHED_POLL_MS = $SchedPollMs
$env:WORKER_POLL_MS = $WorkerPollMs
$env:WORKER_THREADS = $Threads
$env:DB_POOL = $DbPool

docker compose up -d --force-recreate --no-deps app1 | Out-Null
Start-Sleep -Seconds 40

Write-Host "=== warm-up (discard) ==="
.\bench\run.ps1 -Jobs 50 | Out-Null

Write-Host "=== $Name : schedBatch=$SchedBatch schedPoll=${SchedPollMs}ms workerPoll=${WorkerPollMs}ms threads=$Threads dbPool=$DbPool jobs=$Jobs rate=$Rate ==="
.\bench\run.ps1 -Jobs $Jobs -Rate $Rate