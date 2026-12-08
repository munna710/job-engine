package com.jobengine.job_engine.worker;

import com.jobengine.job_engine.job.Job;
import com.jobengine.job_engine.job.JobService;
import com.jobengine.job_engine.queue.RedisJobQueue;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.stream.Collectors;

@Component
@ConditionalOnProperty(name = "jobengine.background.enabled", havingValue = "true", matchIfMissing = true)
public class JobWorker {

    private static final Logger log = LoggerFactory.getLogger(JobWorker.class);

    private final JobService jobService;
    private final RedisJobQueue jobQueue;
    private final MeterRegistry meterRegistry;
    private final Map<String, JobHandler> handlers;
    private final ExecutorService executor;
    private final Semaphore freeThreads;

    public JobWorker(JobService jobService,
                     RedisJobQueue jobQueue,
                     MeterRegistry meterRegistry,
                     List<JobHandler> handlerList,
                     @Value("${jobengine.worker.threads:4}") int threads) {
        this.jobService = jobService;
        this.jobQueue = jobQueue;
        this.meterRegistry = meterRegistry;
        this.handlers = handlerList.stream()
                .collect(Collectors.toMap(JobHandler::jobType, Function.identity()));

        AtomicInteger threadNumber = new AtomicInteger();
        this.executor = Executors.newFixedThreadPool(threads,
                runnable -> new Thread(runnable, "job-worker-" + threadNumber.incrementAndGet()));
        this.freeThreads = new Semaphore(threads);
        log.info("Worker started with {} thread(s)", threads);
    }

    @Scheduled(fixedDelayString = "${jobengine.worker.poll-interval-ms:500}")
    public void pollAndDispatch() {
        while (freeThreads.tryAcquire()) {
            Optional<UUID> next = jobQueue.dequeue();
            if (next.isEmpty()) {
                freeThreads.release();
                return;
            }
            UUID jobId = next.get();
            try {
                executor.submit(() -> {
                    try {
                        process(jobId);
                    } finally {
                        freeThreads.release();
                    }
                });
            } catch (RejectedExecutionException ex) {
                freeThreads.release();
                log.warn("Executor rejected job {} (shutting down?)", jobId);
                return;
            }
        }
    }

    private void process(UUID jobId) {
        Optional<Job> claimed = jobService.claimForExecution(jobId);
        if (claimed.isEmpty()) {
            log.info("Skipping job id={}: could not claim (cancelled, taken, or unknown)", jobId);
            return;
        }

        Job job = claimed.get();
        Duration waited = Duration.between(job.getScheduledAt(), Instant.now());
        meterRegistry.timer("jobengine.job.wait", "type", job.getJobType()).record(waited);

        long startNanos = System.nanoTime();
        log.info("Started job id={} type={} priority={}", job.getId(), job.getJobType(), job.getPriority());
        String outcome = "success";
        try {
            JobHandler handler = handlers.get(job.getJobType());
            if (handler == null) {
                throw new IllegalStateException("No handler for job type " + job.getJobType());
            }
            handler.handle(job.getPayload());
            jobService.markCompleted(job.getId());
        } catch (Exception ex) {
            outcome = "failure";
            log.error("Job id={} type={} failed", job.getId(), job.getJobType(), ex);
            jobService.markDead(job.getId());
        }

        Duration took = Duration.ofNanos(System.nanoTime() - startNanos);
        meterRegistry.timer("jobengine.job.execution",
                "type", job.getJobType(), "outcome", outcome).record(took);
        log.info("Finished job id={} type={} outcome={} in {} ms",
                job.getId(), job.getJobType(), outcome, took.toMillis());
    }

    @PreDestroy
    public void shutdown() {
        executor.shutdown();
        try {
            if (!executor.awaitTermination(30, TimeUnit.SECONDS)) {
                executor.shutdownNow();
            }
        } catch (InterruptedException ex) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}