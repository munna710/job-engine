# Architecture

## Components

All components run inside every application instance; instances are interchangeable
and share only PostgreSQL and Redis.

| Component                                                                             | Responsibility                                                                                                                   |
|---------------------------------------------------------------------------------------|----------------------------------------------------------------------------------------------------------------------------------|
| API (`JobController`, `DeadLetterController`, `WorkerController`, `StatusController`) | Validates and stores jobs; exposes status and monitoring                                                                         |
| `JobScheduler`                                                                        | Every poll interval, atomically claims due `PENDING` jobs (highest priority first) and puts their IDs in Redis                   |
| `RedisJobQueue`                                                                       | Redis sorted set `jobengine:queue:ready`; score = (10 - priority) x 10^13 + scheduled time in ms, so the lowest score pops first |
| `JobWorker`                                                                           | Pops IDs when a thread is free (semaphore = backpressure), claims the job in PostgreSQL, runs the handler on a fixed thread pool |
| `WorkerRegistry`                                                                      | Registers the instance, sends heartbeats, renews the leases of its running jobs                                                  |
| `LeaseRecoverer`                                                                      | Finds `RUNNING` jobs whose lease expired and retries them or sends them to `DEAD`                                                |
| `QueueReconciler`                                                                     | Re-adds `QUEUED` jobs that are missing from Redis                                                                                |
| PostgreSQL                                                                            | Source of truth: jobs, execution history, workers                                                                                |
| Redis                                                                                 | A fast, disposable waiting line of job IDs                                                                                       |

## Data model

Schema is managed by Flyway migrations `V1` to `V7`.

- `jobs`: id (UUID), job_type, payload, status, priority, scheduled_at, retry_count,
  max_retries, last_error, idempotency_key (unique), lease_owner, lease_expires_at,
  current_attempt (fencing token), created_at, updated_at
- `job_executions`: one row per attempt (job_id, attempt, worker_id, started_at,
  finished_at, outcome `RUNNING | SUCCESS | RETRY | DEAD | ABANDONED`, error); unique on (job_id, attempt)
- `workers`: id, host, threads, status (`ACTIVE | STOPPED`), started_at, last_heartbeat_at

Notable indexes: a partial index on `PENDING` jobs ordered by priority and scheduled time
(scheduler query), a partial index on `RUNNING` jobs by lease expiry (recovery query),
and a unique index on `idempotency_key`.

## A job's journey

![Job's journey](docs/images/sequencediagram.png)

## Correctness techniques

| Problem                                            | Technique                                                                                 |
|----------------------------------------------------|-------------------------------------------------------------------------------------------|
| Two schedulers take the same job                   | One atomic `UPDATE ... WHERE id IN (SELECT ... FOR UPDATE SKIP LOCKED) RETURNING *`       |
| Two workers take the same job                      | Compare-and-set: `UPDATE ... WHERE status = 'QUEUED'`; the loser gets 0 rows and moves on |
| Redis hands out a cancelled or unknown ID          | PostgreSQL decides at claim time; Redis is only a hint                                    |
| Duplicate submissions                              | Unique `idempotency_key`; losers of a race read the winner's row                          |
| A slow worker finishes after its job was recovered | Fencing token: finishing requires `current_attempt` to match                              |
| A worker takes more jobs than it has threads       | A semaphore with one permit per thread; permits are released on every path                |

## Failure modes

| The process dies...                                      | State left behind              | Repaired by                                                |
|----------------------------------------------------------|--------------------------------|------------------------------------------------------------|
| after claiming a job as QUEUED, before the Redis enqueue | QUEUED, not in Redis           | `QueueReconciler`                                          |
| after popping from Redis, before claiming                | QUEUED, not in Redis           | `QueueReconciler`                                          |
| while running a job                                      | RUNNING with an expiring lease | `LeaseRecoverer` (attempt marked `ABANDONED`, job retried) |
| after the work finished, before saving the result        | work done, job RUNNING         | Re-run after lease expiry (hence idempotent handlers)      |
| Redis is unavailable                                     | claims are returned to PENDING | Scheduler retries each tick                                |

## Delivery guarantees

At-least-once. Exactly-once execution is not claimed and cannot be provided for handlers
with external side effects. The fencing token protects the database state, not side effects
already performed by a slow worker.

## Observability

- **Logs:** per-job lines at DEBUG; retries (WARN), dead letters (ERROR) and recoveries (WARN)
  at their levels; job id and attempt in every worker log line (MDC)
- **Metrics:** `jobengine.job.wait`, `jobengine.job.execution` (tagged by type and outcome),
  `jobengine.worker.free.threads`, plus Spring Boot's standard metrics
- **Health:** liveness (process only) and readiness (database, Redis, worker heartbeat)
- **Status:** `GET /api/status`

## Configuration that matters

| Setting                                                           | Default in code | Effect                                                        |
|-------------------------------------------------------------------|-----------------|---------------------------------------------------------------|
| `jobengine.scheduler.batch-size` / `poll-interval-ms`             | 10 / 5000       | Scheduler throughput = batch / interval                       |
| `jobengine.worker.threads` / `poll-interval-ms`                   | 4 / 500         | Worker throughput is about threads / poll cycle for tiny jobs |
| `jobengine.lease.duration-ms`                                     | 30000           | Failure detection time versus false recoveries                |
| `jobengine.worker.heartbeat-interval-ms` / `heartbeat-timeout-ms` | 5000 / 15000    | Liveness detection                                            |
| `jobengine.retry.base-delay-ms` / `max-delay-ms`                  | 1000 / 60000    | Backoff                                                       |

See `BENCHMARKS.md` for the effect of these settings on throughput and latency.

## Limitations and future work

- Polling instead of events; a blocking pop and an event-driven scheduler would cut idle cost and latency
- Single PostgreSQL and Redis; no replication or failover
- No authentication, rate limiting or multi-tenancy
- Stale `workers` rows are not cleaned up
- Lease expiry depends on instance clocks
- Recovery takes roughly the lease duration plus the sweeper interval plus the backoff and scheduler tick
- No recurring jobs; no job dependencies