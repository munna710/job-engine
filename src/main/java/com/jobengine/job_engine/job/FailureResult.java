package com.jobengine.job_engine.job;

import java.time.Instant;

public record FailureResult(JobStatus status, Instant nextRunAt) {
}