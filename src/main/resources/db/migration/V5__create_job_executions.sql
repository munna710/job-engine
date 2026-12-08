CREATE TABLE job_executions (
    id          UUID         PRIMARY KEY,
    job_id      UUID         NOT NULL REFERENCES jobs (id) ON DELETE CASCADE,
    attempt     INTEGER      NOT NULL,
    worker_id   VARCHAR(100) NOT NULL,
    started_at  TIMESTAMPTZ  NOT NULL,
    finished_at TIMESTAMPTZ,
    outcome     VARCHAR(20)  NOT NULL,
    error       TEXT,
    CONSTRAINT uq_job_executions_job_attempt UNIQUE (job_id, attempt)
);