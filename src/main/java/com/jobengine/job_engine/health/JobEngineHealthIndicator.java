package com.jobengine.job_engine.health;

import com.jobengine.job_engine.queue.RedisJobQueue;
import com.jobengine.job_engine.worker.WorkerIdentity;
import com.jobengine.job_engine.worker.WorkerNode;
import com.jobengine.job_engine.worker.WorkerRegistryService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.health.contributor.AbstractHealthIndicator;
import org.springframework.boot.health.contributor.Health;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

@Component
public class JobEngineHealthIndicator extends AbstractHealthIndicator {

    private final WorkerRegistryService registry;
    private final WorkerIdentity identity;
    private final RedisJobQueue queue;
    private final boolean backgroundEnabled;
    private final Duration heartbeatTimeout;

    public JobEngineHealthIndicator(WorkerRegistryService registry,
                                    WorkerIdentity identity,
                                    RedisJobQueue queue,
                                    @Value("${jobengine.background.enabled:true}") boolean backgroundEnabled,
                                    @Value("${jobengine.worker.heartbeat-timeout-ms:15000}") long timeoutMillis) {
        this.registry = registry;
        this.identity = identity;
        this.queue = queue;
        this.backgroundEnabled = backgroundEnabled;
        this.heartbeatTimeout = Duration.ofMillis(timeoutMillis);
    }

    @Override
    protected void doHealthCheck(Health.Builder builder) {
        if (!backgroundEnabled) {
            builder.up().withDetail("background", "disabled");
            return;
        }

        builder.withDetail("workerId", identity.id());

        Optional<WorkerNode> self = registry.findById(identity.id());
        if (self.isEmpty() || !"ACTIVE".equals(self.get().getStatus())) {
            builder.down().withDetail("reason", "worker is not registered as ACTIVE");
            return;
        }

        Duration heartbeatAge = Duration.between(self.get().getLastHeartbeatAt(), Instant.now());
        builder.withDetail("heartbeatAgeSeconds", heartbeatAge.toSeconds());
        builder.withDetail("queueDepth", queue.depth());

        if (heartbeatAge.compareTo(heartbeatTimeout) > 0) {
            builder.down().withDetail("reason", "heartbeat is stale");
        } else {
            builder.up();
        }
    }
}