package com.jobengine.job_engine.worker;

import java.util.UUID;

public record JobContext(UUID jobId, String payload, int attempt) {
}