CREATE INDEX idx_jobs_eligible
    ON jobs (priority DESC, scheduled_at ASC)
    WHERE status = 'PENDING';