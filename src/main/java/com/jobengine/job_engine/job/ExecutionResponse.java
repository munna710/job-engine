package com.jobengine.job_engine.job;

import java.time.Instant;

public record ExecutionResponse(
        int attempt,
        String workerId,
        Instant startedAt,
        Instant finishedAt,
        String outcome,
        String error
) {
    public static ExecutionResponse from(JobExecution e) {
        return new ExecutionResponse(e.getAttempt(), e.getWorkerId(), e.getStartedAt(),
                e.getFinishedAt(), e.getOutcome(), e.getError());
    }
}