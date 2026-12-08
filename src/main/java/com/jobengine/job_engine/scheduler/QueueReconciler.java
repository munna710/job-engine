package com.jobengine.job_engine.scheduler;

import com.jobengine.job_engine.job.Job;
import com.jobengine.job_engine.job.JobRepository;
import com.jobengine.job_engine.job.JobStatus;
import com.jobengine.job_engine.queue.RedisJobQueue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;

@Component
@ConditionalOnProperty(name = "jobengine.background.enabled", havingValue = "true", matchIfMissing = true)
public class QueueReconciler {

    private static final Logger log = LoggerFactory.getLogger(QueueReconciler.class);

    private final JobRepository jobRepository;
    private final RedisJobQueue jobQueue;
    private final long staleAfterSeconds;
    private final int batchSize;

    public QueueReconciler(JobRepository jobRepository,
                           RedisJobQueue jobQueue,
                           @Value("${jobengine.reconciler.stale-after-seconds:60}") long staleAfterSeconds,
                           @Value("${jobengine.reconciler.batch-size:100}") int batchSize) {
        this.jobRepository = jobRepository;
        this.jobQueue = jobQueue;
        this.staleAfterSeconds = staleAfterSeconds;
        this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${jobengine.reconciler.interval-ms:30000}")
    public void reEnqueueStaleQueuedJobs() {
        Instant cutoff = Instant.now().minusSeconds(staleAfterSeconds);
        List<Job> stale = jobRepository.findStaleByStatus(
                JobStatus.QUEUED, cutoff, PageRequest.of(0, batchSize));

        int restored = 0;
        for (Job job : stale) {
            try {
                if (jobQueue.enqueueIfAbsent(job)) {
                    restored++;
                    log.warn("Restored missing queue entry for job id={} type={}",
                            job.getId(), job.getJobType());
                }
            } catch (RuntimeException ex) {
                log.error("Could not re-enqueue job id={}", job.getId(), ex);
            }
        }
        if (restored > 0) {
            log.warn("Re-enqueued {} stale QUEUED job(s)", restored);
        }
    }
}