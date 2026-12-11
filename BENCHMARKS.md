# Benchmarks

All numbers below were measured on a single development laptop. They describe
this setup only. They are not a claim about production capacity.

## Environment

- Machine: AMD Ryzen 5 5600H (6 cores / 12 threads), 7.3 GB RAM, Windows 11.
  The Docker Desktop VM is limited to about 3.5 GiB of that.
- Docker Desktop with WSL2. Load generator, application, PostgreSQL and Redis all
  run on the same machine and compete for the same CPU and disk.
- Application: Java 25, Spring Boot 4.2.0, one container (heap limit 256 MB,
  container limit 400 MB), commit `ec0648f`. Per-job log lines were written at
  INFO level during these measurements (about three lines per job).
- PostgreSQL 16 and Redis 7 in containers; database connection pool size 10
- Job type: `SLEEP` with payload `0` (a no-op), so these runs measure the system's
  own overhead (scheduling, queueing, claiming, recording), not business work.

## Method

- Load generator: `bench/Benchmark.java`, 16 concurrent HTTP clients submitting
  `POST /api/jobs`. Optional `--rate` mode submits at a fixed rate.
- Each run: restart the app with the stated settings, run a 50-job warm-up
  (discarded), truncate all data, run the measurement.
- Metrics are computed in PostgreSQL from the `job_executions` and `jobs` tables
  (`bench/results.sql`, `percentile_cont`):
    - queue wait = execution start minus scheduled time
    - end to end = execution finish minus job creation
    - throughput = jobs completed / (last finish minus first creation)
- A run is valid only if jobs submitted = jobs completed = rows recorded.
  Runs that failed this check were discarded.
- Two kinds of test: **burst** (submit everything at once, measures drain speed)
  and **steady rate** (submit at a fixed rate below capacity, measures the
  latency a job experiences). Queue-wait percentiles from burst runs of different
  sizes are not comparable with each other.

## Results 1: burst throughput, one setting changed at a time (cumulative)

| Run | Change                                                                 | Jobs  | Throughput (jobs/s)                              |
|-----|------------------------------------------------------------------------|-------|--------------------------------------------------|
| B0  | defaults: scheduler batch 10 / poll 5 s, worker poll 500 ms, 2 threads | 300   | 2.0                                              |
| E1  | scheduler batch 100                                                    | 300   | 3.8                                              |
| E2  | worker poll 50 ms                                                      | 1000  | 20.0                                             |
| E3  | scheduler poll 500 ms                                                  | 2000  | 37.6                                             |
| E4  | worker threads 8                                                       | 5000  | 109.8 (first run), 147.7 (clean repeat)          |
| F1  | worker poll 10 ms                                                      | 10000 | 240.1 and 176.0 (two runs, spread not explained) |
| F2  | scheduler batch 500                                                    | 10000 | 292.1, 297.1, 295.8                              |

Notes:
- B0 through E3 match a simple capacity model (scheduler = batch / poll interval;
  workers = threads / poll cycle) within about 6%.
- E4's first run (109.8) was an outlier with a long execution-time tail; the
  repeat gave 147.7 = 8 threads / 54 ms cycle. Run-to-run spread on this machine
  was up to about 25% in some configurations.
- **F2 is limited by the load generator** (it could submit about 300 jobs/s).
  The system kept up (queue wait p50 0.6 s, p95 about 0.9 to 1.2 s), so its true
  peak is higher than 296 jobs/s, and unknown.

## Results 2: latency under a steady load below capacity

| Config                                                       | Rate       | Queue wait p50 | p95     | p99     | End to end p50 | p95     |
|--------------------------------------------------------------|------------|----------------|---------|---------|----------------|---------|
| Baseline (batch 10, scheduler 5 s, worker 500 ms, 2 threads) | 1 job/s    | 3.23 s         | 4.88 s  | 5.00 s  | 3.25 s         | 4.89 s  |
| Tuned (batch 100, scheduler 500 ms, worker 10 ms, 8 threads) | 40 jobs/s  | 0.312 s        | 0.531 s | 0.564 s | 0.322 s        | 0.541 s |

Job execution itself took a median of 8 to 9 ms in these runs.

## Where the time went

- Baseline: the scheduler claimed 10 jobs every 5 seconds, so it was the
  bottleneck (2 jobs/s); workers were about 1% busy.
- After tuning, throughput became limited by the worker poll cycle, then by the
  scheduler batch, and finally by the load generator.
- Burst latency is dominated by backlog (queueing), not by job execution time.

## What this does not show

- Multi-instance throughput was not benchmarked (multi-instance behavior was
  tested for correctness: work spread evenly, no job completed twice, and jobs of
  a killed worker were recovered).
- No real workload, only no-op jobs. Real jobs that take longer change the
  picture (the worker thread count becomes the limit).
- The peak capacity of one instance was not found.
- Idle cost of fast polling: with the tuned settings (worker poll 10 ms, 8 threads)
  the idle application used 4.1 to 4.4% of one core and 314 MiB; with the baseline
  settings it used 0.6 to 1.6% of one core and 286 MiB (three samples each).
- No claim is made about jobs per second beyond what is in the tables above.

## Reproducing

```powershell
.\mvnw -DskipTests package
$env:COMPOSE_PROFILES = "cluster"
docker compose build
.\bench\experiment.ps1 -Name F2 -SchedBatch 500 -WorkerPollMs 10 -SchedPollMs 500 -Threads 8 -Jobs 10000
.\bench\experiment.ps1 -Name steady -SchedBatch 100 -WorkerPollMs 10 -SchedPollMs 500 -Threads 8 -Rate 40 -Jobs 2400
```