ALTER TABLE jobs ADD COLUMN idempotency_key VARCHAR(100);

CREATE UNIQUE INDEX uq_jobs_idempotency_key ON jobs (idempotency_key);