package com.jobengine.job_engine.scheduler;

import com.jobengine.job_engine.job.Job;
import com.jobengine.job_engine.job.JobService;
import com.jobengine.job_engine.queue.RedisJobQueue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@ConditionalOnProperty(name = "jobengine.background.enabled", havingValue = "true", matchIfMissing = true)
public class JobScheduler {

    private static final Logger log = LoggerFactory.getLogger(JobScheduler.class);

    private final JobService jobService;
    private final RedisJobQueue jobQueue;
    private final int batchSize;


    public JobScheduler(JobService jobService,
                        RedisJobQueue jobQueue,
                        @Value("${jobengine.scheduler.batch-size:10}") int batchSize) {
        this.jobService = jobService;
        this.jobQueue = jobQueue;
        this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${jobengine.scheduler.poll-interval-ms:5000}")
    public void pollEligibleJobs() {
        List<Job> claimed = jobService.claimBatchForQueueing(batchSize);
        if (claimed.isEmpty()) {
            return;
        }

        log.info("Claimed {} job(s) for queueing", claimed.size());
        for (int i = 0; i < claimed.size(); i++) {
            Job job = claimed.get(i);
            try {
                jobQueue.enqueue(job);
                log.debug("Enqueued job id={} type={} priority={}",
                        job.getId(), job.getJobType(), job.getPriority());
            } catch (RuntimeException ex) {
                int remaining = claimed.size() - i;
                log.warn("Could not enqueue job id={} ({}). Returning {} claimed job(s) to PENDING",
                        job.getId(), ex.getMessage(), remaining);
                for (Job notEnqueued : claimed.subList(i, claimed.size())) {
                    jobService.markPending(notEnqueued.getId());
                }
                return;
            }
        }
    }
}