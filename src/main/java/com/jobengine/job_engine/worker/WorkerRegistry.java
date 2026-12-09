package com.jobengine.job_engine.worker;

import com.jobengine.job_engine.job.JobService;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "jobengine.background.enabled", havingValue = "true", matchIfMissing = true)
public class WorkerRegistry {

    private static final Logger log = LoggerFactory.getLogger(WorkerRegistry.class);

    private final WorkerRegistryService service;
    private final WorkerIdentity identity;
    private final int threads;
    private final JobService jobService;

    public WorkerRegistry(WorkerRegistryService service,
                          WorkerIdentity identity,
                          @Value("${jobengine.worker.threads:4}") int threads, JobService jobService) {
        this.service = service;
        this.identity = identity;
        this.threads = threads;
        this.jobService = jobService;
    }

    @PostConstruct
    public void register() {
        service.register(identity.id(), identity.host(), threads);
        log.info("Registered worker id={} host={} threads={}", identity.id(), identity.host(), threads);
    }

    @Scheduled(fixedDelayString = "${jobengine.worker.heartbeat-interval-ms:5000}")
    public void heartbeat() {
        try {
            if (!service.heartbeat(identity.id())) {
                log.warn("Heartbeat found no active registration for {}; registering again", identity.id());
                service.register(identity.id(), identity.host(), threads);
            }
            jobService.renewLeases(identity.id());
        } catch (RuntimeException ex) {
            log.error("Heartbeat failed for worker {}", identity.id(), ex);
        }
    }

    @PreDestroy
    public void deregister() {
        try {
            service.markStopped(identity.id());
            log.info("Worker {} marked STOPPED", identity.id());
        } catch (RuntimeException ex) {
            log.warn("Could not mark worker {} as stopped", identity.id(), ex);
        }
    }
}