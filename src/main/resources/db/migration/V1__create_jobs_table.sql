CREATE TABLE jobs (
    id            UUID         PRIMARY KEY,
    job_type      VARCHAR(100) NOT NULL,
    payload       TEXT,
    status        VARCHAR(20)  NOT NULL,
    priority      INTEGER      NOT NULL DEFAULT 5,
    scheduled_at  TIMESTAMPTZ  NOT NULL,
    retry_count   INTEGER      NOT NULL DEFAULT 0,
    max_retries   INTEGER      NOT NULL DEFAULT 3,
    created_at    TIMESTAMPTZ  NOT NULL,
    updated_at    TIMESTAMPTZ  NOT NULL,
    CONSTRAINT chk_jobs_status CHECK (
        status IN ('PENDING', 'QUEUED', 'RUNNING', 'COMPLETED', 'DEAD', 'CANCELLED')
    )
);