package com.jobengine.job_engine.job;

import java.time.Instant;
import java.util.UUID;

public record JobResponse(
        UUID id,
        String jobType,
        String payload,
        JobStatus status,
        int priority,
        Instant scheduledAt,
        int retryCount,
        int maxRetries,
        String lastError,
        String leaseOwner,
        Instant leaseExpiresAt,
        int currentAttempt,
        Instant createdAt,
        Instant updatedAt
) {
    public static JobResponse from(Job job) {
        return new JobResponse(
                job.getId(),
                job.getJobType(),
                job.getPayload(),
                job.getStatus(),
                job.getPriority(),
                job.getScheduledAt(),
                job.getRetryCount(),
                job.getMaxRetries(),
                job.getLastError(),
                job.getLeaseOwner(),
                job.getLeaseExpiresAt(),
                job.getCurrentAttempt(),
                job.getCreatedAt(),
                job.getUpdatedAt()
        );
    }
}