package com.jobengine.job_engine.scheduler;

import com.jobengine.job_engine.job.Job;
import com.jobengine.job_engine.job.JobRepository;
import com.jobengine.job_engine.job.JobService;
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

public class JobScheduler {

    private static final Logger log = LoggerFactory.getLogger(JobScheduler.class);

    private final JobRepository jobRepository;
    private final JobService jobService;
    private final RedisJobQueue jobQueue;
    private final int batchSize;

    public JobScheduler(JobRepository jobRepository,
                        JobService jobService,
                        RedisJobQueue jobQueue,
                        @Value("${jobengine.scheduler.batch-size:10}") int batchSize) {
        this.jobRepository = jobRepository;
        this.jobService = jobService;
        this.jobQueue = jobQueue;
        this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${jobengine.scheduler.poll-interval-ms:5000}")
    public void pollEligibleJobs() {
        List<Job> eligible = jobRepository.findEligible(
                JobStatus.PENDING, Instant.now(), PageRequest.of(0, batchSize));

        if (eligible.isEmpty()) {
            return;
        }

        log.info("Found {} eligible job(s)", eligible.size());
        for (Job job : eligible) {
            if (!jobService.markQueued(job.getId())) {
                log.info("Skipped job id={}: already taken or cancelled", job.getId());
                continue;
            }
            try {
                jobQueue.enqueue(job);
                log.info("Enqueued job id={} type={} priority={}",
                        job.getId(), job.getJobType(), job.getPriority());
            } catch (RuntimeException ex) {
                log.error("Could not enqueue job id={}; reverting to PENDING", job.getId(), ex);
                jobService.markPending(job.getId());
            }
        }
    }
}