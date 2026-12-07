package com.jobengine.job_engine.job;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public record JobRequest(
        @NotBlank @Size(max = 100) String jobType,
        @Size(max = 10000) String payload,
        @Min(1) @Max(10) Integer priority,
        Instant scheduledAt,
        @Min(0) @Max(10) Integer maxRetries
) {
    public static final int DEFAULT_PRIORITY = 5;
    public static final int DEFAULT_MAX_RETRIES = 3;
}