package com.jobengine.job_engine.health;

import com.jobengine.job_engine.queue.RedisJobQueue;
import com.jobengine.job_engine.worker.WorkerIdentity;
import com.jobengine.job_engine.worker.WorkerNode;
import com.jobengine.job_engine.worker.WorkerRegistryService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.Status;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class JobEngineHealthIndicatorTest {

    @Mock
    private WorkerRegistryService registry;
    @Mock
    private RedisJobQueue queue;

    private final WorkerIdentity identity = new WorkerIdentity("test-worker");

    private JobEngineHealthIndicator indicator(boolean backgroundEnabled) {
        return new JobEngineHealthIndicator(registry, identity, queue, backgroundEnabled, 15_000);
    }

    private WorkerNode nodeWithHeartbeat(Instant lastHeartbeat) {
        WorkerNode node = new WorkerNode("test-worker", "localhost", 2);
        ReflectionTestUtils.setField(node, "lastHeartbeatAt", lastHeartbeat);
        return node;
    }

    @Test
    void isUpWhenTheHeartbeatIsFresh() {
        when(registry.findById("test-worker")).thenReturn(Optional.of(nodeWithHeartbeat(Instant.now())));
        when(queue.depth()).thenReturn(7L);

        Health health = indicator(true).health();

        assertThat(health.getStatus()).isEqualTo(Status.UP);
        assertThat(health.getDetails()).containsEntry("queueDepth", 7L);
    }

    @Test
    void isDownWhenTheHeartbeatIsStale() {
        when(registry.findById("test-worker"))
                .thenReturn(Optional.of(nodeWithHeartbeat(Instant.now().minusSeconds(60))));

        Health health = indicator(true).health();

        assertThat(health.getStatus()).isEqualTo(Status.DOWN);
        assertThat(health.getDetails()).containsEntry("reason", "heartbeat is stale");
    }

    @Test
    void isDownWhenTheWorkerIsNotRegistered() {
        when(registry.findById("test-worker")).thenReturn(Optional.empty());

        assertThat(indicator(true).health().getStatus()).isEqualTo(Status.DOWN);
    }

    @Test
    void isDownWhenRedisFails() {
        when(registry.findById("test-worker")).thenReturn(Optional.of(nodeWithHeartbeat(Instant.now())));
        when(queue.depth()).thenThrow(new IllegalStateException("redis is down"));

        assertThat(indicator(true).health().getStatus()).isEqualTo(Status.DOWN);
    }

    @Test
    void isUpAndQuietWhenBackgroundWorkIsDisabled() {
        Health health = indicator(false).health();

        assertThat(health.getStatus()).isEqualTo(Status.UP);
        verifyNoInteractions(registry, queue);
    }
}