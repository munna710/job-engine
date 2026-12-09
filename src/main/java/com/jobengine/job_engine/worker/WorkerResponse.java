package com.jobengine.job_engine.worker;

import java.time.Instant;

public record WorkerResponse(
        String id,
        String host,
        int threads,
        String status,
        boolean alive,
        Instant startedAt,
        Instant lastHeartbeatAt
) {
}