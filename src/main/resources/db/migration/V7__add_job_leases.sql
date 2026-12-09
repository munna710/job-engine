ALTER TABLE jobs
    ADD COLUMN lease_owner      VARCHAR(100),
    ADD COLUMN lease_expires_at TIMESTAMPTZ,
    ADD COLUMN current_attempt  INTEGER NOT NULL DEFAULT 0;

CREATE INDEX idx_jobs_lease_expiry ON jobs (lease_expires_at) WHERE status = 'RUNNING';