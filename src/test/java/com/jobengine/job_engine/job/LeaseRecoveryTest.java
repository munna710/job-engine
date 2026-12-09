package com.jobengine.job_engine.job;

import com.jobengine.job_engine.TestcontainersConfiguration;
import com.jobengine.job_engine.queue.RedisJobQueue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class LeaseRecoveryTest {

    @Autowired
    private JobService jobService;
    @Autowired
    private JobRepository jobRepository;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private StringRedisTemplate redis;

    @BeforeEach
    void cleanUp() {
        jobRepository.deleteAll();
        redis.delete(RedisJobQueue.QUEUE_KEY);
    }

    private Job newQueuedJob() {
        Job job = jobService.createJob(new JobRequest("SLEEP", "10", 5, null, 3));
        jobService.markQueued(job.getId());
        return job;
    }

    private List<Job> expiredLeases() {
        return jobRepository.findExpiredLeases(JobStatus.RUNNING, Instant.now(), PageRequest.of(0, 10));
    }

    @Test
    void renewingTheLeaseKeepsAJobFromBeingRecovered() {
        Job job = newQueuedJob();
        jobService.claim(job.getId(), "worker-a", "t1").orElseThrow();
        jdbc.update("UPDATE jobs SET lease_expires_at = now() - interval '1 second' WHERE id = ?", job.getId());
        assertThat(expiredLeases()).hasSize(1);

        assertThat(jobService.renewLeases("worker-a")).isEqualTo(1);

        assertThat(expiredLeases()).isEmpty();
    }

    @Test
    void zombieWorkerCannotCompleteAJobThatWasRecovered() {
        Job job = newQueuedJob();
        Claim first = jobService.claim(job.getId(), "worker-a", "t1").orElseThrow();
        assertThat(first.attempt()).isEqualTo(1);

        // worker-a stops renewing: its lease expires and the sweeper recovers the job
        jdbc.update("UPDATE jobs SET lease_expires_at = now() - interval '1 minute' WHERE id = ?", job.getId());
        Job expired = expiredLeases().get(0);
        assertThat(jobService.recoverAbandoned(expired)).isTrue();
        assertThat(jobService.getJob(job.getId()).getStatus()).isEqualTo(JobStatus.PENDING);

        // simulate the scheduler re-queueing it, and worker-b taking it
        jdbc.update("UPDATE jobs SET status = 'QUEUED' WHERE id = ?", job.getId());
        Claim second = jobService.claim(job.getId(), "worker-b", "t1").orElseThrow();
        assertThat(second.attempt()).isEqualTo(2);

        // worker-a wakes up and reports success for its OLD attempt: it must be rejected
        assertThat(jobService.markCompleted(job.getId(), 1)).isFalse();
        assertThat(jobService.getJob(job.getId()).getStatus()).isEqualTo(JobStatus.RUNNING);

        // worker-b finishes normally
        assertThat(jobService.markCompleted(job.getId(), 2)).isTrue();
        assertThat(jobService.getJob(job.getId()).getStatus()).isEqualTo(JobStatus.COMPLETED);
    }
}