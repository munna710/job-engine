package com.jobengine.job_engine.worker;

import com.jobengine.job_engine.job.*;
import com.jobengine.job_engine.queue.RedisJobQueue;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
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
    private final WorkerIdentity identity;
    private volatile Instant lastQueueWarning = Instant.EPOCH;

    public JobWorker(JobService jobService,
                     RedisJobQueue jobQueue,
                     MeterRegistry meterRegistry,
                     List<JobHandler> handlerList,
                     @Value("${jobengine.worker.threads:4}") int threads, WorkerIdentity identity) {
        this.jobService = jobService;
        this.jobQueue = jobQueue;
        this.meterRegistry = meterRegistry;
        this.handlers = handlerList.stream()
                .collect(Collectors.toMap(JobHandler::jobType, Function.identity()));
        this.identity = identity;

        AtomicInteger threadNumber = new AtomicInteger();
        this.executor = Executors.newFixedThreadPool(threads,
                runnable -> new Thread(runnable, "job-worker-" + threadNumber.incrementAndGet()));
        this.freeThreads = new Semaphore(threads);
        meterRegistry.gauge("jobengine.worker.free.threads", freeThreads, Semaphore::availablePermits);
        log.info("Worker started with {} thread(s)", threads);

    }

    @Scheduled(fixedDelayString = "${jobengine.worker.poll-interval-ms:500}")
    public void pollAndDispatch() {
        while (freeThreads.tryAcquire()) {
            Optional<UUID> next;
            try {
                next = jobQueue.dequeue();
            } catch (RuntimeException ex) {
                freeThreads.release(); // never keep a permit that was not used
                warnQueueUnavailable(ex);
                return;
            }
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

    /** Logs at most once every 30 seconds, so an outage does not flood the log. */
    private void warnQueueUnavailable(RuntimeException ex) {
        Instant now = Instant.now();
        if (Duration.between(lastQueueWarning, now).toSeconds() >= 30) {
            lastQueueWarning = now;
            log.warn("Could not read from the job queue (is Redis down?): {}", ex.getMessage());
        }
    }

    private void process(UUID jobId) {
        Optional<Claim> claimed = jobService.claim(jobId, identity.id(), Thread.currentThread().getName());
        if (claimed.isEmpty()) {
            log.debug("Skipping job {}: could not claim (cancelled, taken, or unknown)", jobId);
            return;
        }

        Job job = claimed.get().job();
        int attempt = claimed.get().attempt();

        // The MDC values are attached to this thread until the block ends,
        // then removed, because pool threads are reused for the next job.
        try (MDC.MDCCloseable ignoredJob = MDC.putCloseable("jobId", job.getId().toString());
             MDC.MDCCloseable ignoredAttempt = MDC.putCloseable("attempt", String.valueOf(attempt))) {
            runClaimedJob(job, attempt);
        }
    }

    private void runClaimedJob(Job job, int attempt) {
        Duration waited = Duration.between(job.getScheduledAt(), Instant.now());
        meterRegistry.timer("jobengine.job.wait", "type", job.getJobType()).record(waited);

        long startNanos = System.nanoTime();
        log.debug("Started type={} priority={}", job.getJobType(), job.getPriority());
        String outcome = "success";
        try {
            JobHandler handler = handlers.get(job.getJobType());
            if (handler == null) {
                throw new PermanentJobException("No handler for job type " + job.getJobType());
            }
            handler.handle(new JobContext(job.getId(), job.getPayload(), attempt));
            jobService.markCompleted(job.getId(), attempt);
        } catch (Exception ex) {
            if (ex instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            boolean retryable = !(ex instanceof PermanentJobException);
            FailureResult result = jobService.recordFailure(job, attempt, describe(ex), retryable);
            if (result.status() == JobStatus.PENDING) {
                outcome = "retry";
                log.warn("Failed type={}: {}. Retry scheduled for {}",
                        job.getJobType(), describe(ex), result.nextRunAt());
            } else {
                outcome = "dead";
                log.error("Moved to DEAD type={}: {}", job.getJobType(), describe(ex));
            }
        }

        Duration took = Duration.ofNanos(System.nanoTime() - startNanos);
        meterRegistry.timer("jobengine.job.execution",
                "type", job.getJobType(), "outcome", outcome).record(took);
        log.debug("Finished type={} outcome={} in {} ms", job.getJobType(), outcome, took.toMillis());
    }

    private static String describe(Exception ex) {
        return ex.getClass().getSimpleName() + ": " + ex.getMessage();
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