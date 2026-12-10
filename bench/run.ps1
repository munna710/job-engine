param(
    [int]$Jobs = 300,
    [string]$Payload = "0",
    [int]$Concurrency = 16,
    [string]$Url = "http://localhost:8081",
    [int]$TimeoutSeconds = 900,
    [double]$Rate = 0
)

docker exec jobengine-postgres psql -U jobengine -d jobengine -c "TRUNCATE TABLE jobs CASCADE;" | Out-Null
docker exec jobengine-redis redis-cli DEL jobengine:queue:ready | Out-Null

java .\bench\Benchmark.java --jobs $Jobs --concurrency $Concurrency --payload $Payload --url $Url --rate $Rate

$deadline = (Get-Date).AddSeconds($TimeoutSeconds)
$done = 0
do {
    Start-Sleep -Seconds 2
    $output = (docker exec jobengine-postgres psql -U jobengine -d jobengine -t -A -c "SELECT count(*) FROM jobs WHERE status = 'COMPLETED';" 2>&1 | Out-String).Trim()
    if ($output -notmatch '^\d+$') {
        Write-Host "Query failed: $output"
        break
    }
    $done = [int]$output
} while ($done -lt $Jobs -and (Get-Date) -lt $deadline)

Write-Host "completed: $done / $Jobs"
Get-Content .\bench\results.sql | docker exec -i jobengine-postgres psql -U jobengine -d jobengine