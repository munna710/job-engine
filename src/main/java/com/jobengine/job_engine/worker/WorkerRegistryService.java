package com.jobengine.job_engine.worker;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Service
public class WorkerRegistryService {

    private final WorkerNodeRepository repository;
    private final Duration heartbeatTimeout;

    public WorkerRegistryService(WorkerNodeRepository repository,
                                 @Value("${jobengine.worker.heartbeat-timeout-ms:15000}") long timeoutMillis) {
        this.repository = repository;
        this.heartbeatTimeout = Duration.ofMillis(timeoutMillis);
    }

    @Transactional
    public void register(String id, String host, int threads) {
        repository.save(new WorkerNode(id, host, threads));
    }

    /** Returns false if this worker is unknown or stopped, so the caller can re-register. */
    @Transactional
    public boolean heartbeat(String id) {
        return repository.heartbeat(id, Instant.now()) == 1;
    }

    @Transactional
    public void markStopped(String id) {
        repository.markStopped(id, Instant.now());
    }

    @Transactional(readOnly = true)
    public List<WorkerResponse> listWorkers() {
        Instant cutoff = Instant.now().minus(heartbeatTimeout);
        return repository.findTop100ByOrderByStartedAtDesc().stream()
                .map(w -> new WorkerResponse(
                        w.getId(), w.getHost(), w.getThreads(), w.getStatus(),
                        "ACTIVE".equals(w.getStatus()) && w.getLastHeartbeatAt().isAfter(cutoff),
                        w.getStartedAt(), w.getLastHeartbeatAt()))
                .toList();
    }

    @Transactional(readOnly = true)
    public Optional<WorkerNode> findById(String id) {
        return repository.findById(id);
    }
}