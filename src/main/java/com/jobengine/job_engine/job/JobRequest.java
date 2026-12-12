package com.jobengine.job_engine.job;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

public record JobRequest(
        @Schema(description = "Type of job; selects the handler that runs it", example = "SEND_EMAIL")
        @NotBlank @Size(max = 100) String jobType,

        @Schema(description = "Free-form input for the handler", example = "welcome email for user 42")
        @Size(max = 10000) String payload,

        @Schema(description = "1 (lowest) to 10 (highest). Default 5.", example = "8")
        @Min(1) @Max(10) Integer priority,

        @Schema(description = "When the job becomes eligible (UTC). Default: now.", example = "2026-12-20T09:00:00Z")
        Instant scheduledAt,

        @Schema(description = "Retries allowed after the first attempt, 0 to 10. Default 3.", example = "3")
        @Min(0) @Max(10) Integer maxRetries
) {
    public static final int DEFAULT_PRIORITY = 5;
    public static final int DEFAULT_MAX_RETRIES = 3;
}