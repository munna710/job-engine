package com.jobengine.job_engine.scheduler;

import com.jobengine.job_engine.job.Job;
import com.jobengine.job_engine.job.JobRepository;
import com.jobengine.job_engine.job.JobService;
import com.jobengine.job_engine.job.JobStatus;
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
public class LeaseRecoverer {

    private static final Logger log = LoggerFactory.getLogger(LeaseRecoverer.class);

    private final JobRepository jobRepository;
    private final JobService jobService;
    private final int batchSize;

    public LeaseRecoverer(JobRepository jobRepository,
                          JobService jobService,
                          @Value("${jobengine.recovery.batch-size:50}") int batchSize) {
        this.jobRepository = jobRepository;
        this.jobService = jobService;
        this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${jobengine.recovery.interval-ms:10000}")
    public void recoverAbandonedJobs() {
        List<Job> expired = jobRepository.findExpiredLeases(
                JobStatus.RUNNING, Instant.now(), PageRequest.of(0, batchSize));

        for (Job job : expired) {
            try {
                if (jobService.recoverAbandoned(job)) {
                    log.warn("Recovered abandoned job id={} type={} attempt={} (owner was {})",
                            job.getId(), job.getJobType(), job.getCurrentAttempt(), job.getLeaseOwner());
                }
            } catch (RuntimeException ex) {
                log.error("Could not recover job id={}", job.getId(), ex);
            }
        }
    }
}