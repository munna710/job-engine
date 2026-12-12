# Distributed Job Scheduling and Execution Engine

A job scheduling and execution platform built with Java 25, Spring Boot 4, PostgreSQL
and Redis. Clients submit jobs over a REST API; the system schedules them (immediately
or at a future time, by priority), distributes them across multiple worker instances,
runs them concurrently, retries failures with exponential backoff, recovers jobs from
crashed workers, and keeps failed jobs in a dead-letter state for inspection.

I built this to learn distributed-systems fundamentals, so the emphasis is on
correctness under concurrency and failure, and on measuring instead of assuming.

## What it does

- **Job submission API** with validation, priorities (1 to 10) and delayed execution
- **Idempotent submission** via an `Idempotency-Key` header (duplicate submissions
  return the original job)
- **Scheduler** that claims due jobs in priority order using
  `SELECT ... FOR UPDATE SKIP LOCKED`, so several scheduler instances never take the same job
- **Redis sorted set** as the work queue; PostgreSQL stays the source of truth
- **Worker** with a bounded thread pool and backpressure; atomic claim of each job
- **Retries** with exponential backoff and jitter, a retry limit, and permanent-vs-transient
  failure handling
- **Dead-letter state** (`DEAD`) with an API to list and requeue jobs
- **Crash recovery**: worker heartbeats, per-job leases, a recovery sweeper, and a fencing
  token so a worker that lost its lease cannot overwrite the new owner's result
- **Redis/PostgreSQL reconciliation** that repairs lost queue entries
- **Execution history** (one row per attempt), Micrometer metrics, structured log context,
  liveness/readiness health checks, and a status endpoint
- **OpenAPI/Swagger UI** documentation

## Architecture at a glance

![Job Engine Architecture](docs/images/architecture.png)

Every application instance runs all of these roles. See [ARCHITECTURE.md](ARCHITECTURE.md)
for details.

## Job lifecycle

![job lifecycle](docs/images/statediagram.png)

## Quick start

Requirements: Java 25, Docker (with Compose).

```bash
# 1. Start PostgreSQL and Redis
docker compose up -d postgres redis

# 2. Run the application (port 8080)
./mvnw spring-boot:run
```

Open the interactive API docs at <http://localhost:8080/swagger-ui.html>, or:

```bash
curl -X POST http://localhost:8080/api/jobs \
  -H "Content-Type: application/json" \
  -H "Idempotency-Key: demo-1" \
  -d '{"jobType":"SLEEP","payload":"1000","priority":8}'
```

Built-in demo job types: `SLEEP` (sleeps for `payload` milliseconds) and `FLAKY`
(fails the first N attempts; payload `2` = fail twice, `permanent` = never retry).

### Run several instances

```bash
./mvnw -DskipTests package
docker compose --profile cluster up -d --build
```

Starts three app instances on ports 8081 to 8083 with worker ids `worker-1` to `worker-3`.

### Tests

```bash
./mvnw test      # needs Docker: integration tests start PostgreSQL and Redis with Testcontainers
```

## Endpoints

| Method and path                       | Purpose                                          |
|---------------------------------------|--------------------------------------------------|
| `POST /api/jobs`                      | Submit a job (optional `Idempotency-Key` header) |
| `GET /api/jobs/{id}`                  | Job details                                      |
| `GET /api/jobs?status=&page=&size=`   | List jobs, newest first                          |
| `POST /api/jobs/{id}/cancel`          | Cancel a PENDING or QUEUED job                   |
| `GET /api/jobs/{id}/executions`       | Attempt history                                  |
| `GET /api/dead-letters`               | Jobs in the DEAD state                           |
| `POST /api/dead-letters/{id}/requeue` | Give a dead job more retries                     |
| `GET /api/workers`                    | Registered workers and liveness                  |
| `GET /api/status`                     | Queue depth, job counts per state, worker counts |
| `GET /actuator/health/readiness`      | Readiness (database, Redis, worker heartbeat)    |
| `GET /actuator/health/liveness`       | Liveness                                         |

Full, interactive reference: Swagger UI at `/swagger-ui.html`; a saved copy is in
[docs/openapi.json](docs/openapi.json).

## Reliability guarantees

- **Delivery is at-least-once.** A job can run more than once (for example after a worker
  crash), so job handlers must be idempotent. This system does **not** provide exactly-once execution.
- A job is never completed by two workers: every state change is a compare-and-set in
  PostgreSQL, and results from a worker that lost its lease are rejected.
- Jobs accepted while Redis is down stay in PostgreSQL and are processed after Redis returns.

## Performance

Measured on one development laptop (Ryzen 5 5600H, 7.3 GB RAM; load generator, app,
PostgreSQL and Redis all on the same machine) with no-op jobs. Full method, spread and
limits are in [BENCHMARKS.md](BENCHMARKS.md).

- Default settings processed a 300-job burst at **2.0 jobs/s**; after tuning configuration only,
  a 10,000-job burst ran at **about 296 jobs/s** (limited by the load generator, so the true
  peak is higher and unknown).
- Under a steady, non-overloaded load, the typical wait before a job starts fell from
  **3.2 s to 0.31 s** (median).

## Known limitations

- Single PostgreSQL and Redis instance (no high availability); the scheduler and workers
  poll instead of being event-driven
- No authentication or authorization; the Swagger UI and actuator endpoints are open
- Only demo job types; no recurring (cron) jobs
- Lease expiry uses application clocks, so large clock skew between instances would cause
  early or late recovery
- `GET /api/status` counts jobs with a table scan, which would need caching at large sizes
- Multi-instance throughput was tested for correctness, not benchmarked

## Project documents

[ARCHITECTURE.md](ARCHITECTURE.md) · [BENCHMARKS.md](BENCHMARKS.md) · more to come:
DESIGN_DECISIONS.md, TESTING.md, API_DOCUMENTATION.md