package com.jobengine.job_engine.worker;

import com.jobengine.job_engine.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)

class WorkerRegistryServiceTest {

    @Autowired
    private WorkerRegistryService service;
    @Autowired
    private WorkerNodeRepository repository;

    @BeforeEach
    void cleanUp() {
        repository.deleteAll();
    }

    @Test
    void heartbeatMovesTheLastHeartbeatForward() throws Exception {
        service.register("test-worker-1", "localhost", 2);
        Instant first = repository.findById("test-worker-1").orElseThrow().getLastHeartbeatAt();

        Thread.sleep(50);
        assertThat(service.heartbeat("test-worker-1")).isTrue();

        Instant second = repository.findById("test-worker-1").orElseThrow().getLastHeartbeatAt();
        assertThat(second).isAfter(first);
    }

    @Test
    void stoppedWorkerIsNotAlive() {
        service.register("test-worker-2", "localhost", 2);
        assertThat(isAlive("test-worker-2")).isTrue();

        service.markStopped("test-worker-2");

        assertThat(isAlive("test-worker-2")).isFalse();
        assertThat(service.heartbeat("test-worker-2")).isFalse(); // stopped workers can't heartbeat
    }

    private boolean isAlive(String id) {
        return service.listWorkers().stream()
                .filter(w -> w.id().equals(id))
                .findFirst()
                .orElseThrow()
                .alive();
    }
}