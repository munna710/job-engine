package com.jobengine.job_engine.job;

import com.jobengine.job_engine.queue.RedisJobQueue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class JobServiceFailureHandlingTest {

    @Mock
    private JobRepository jobRepository;
    @Mock
    private JobExecutionRepository executionRepository;
    @Mock
    private RedisJobQueue jobQueue;
    @Mock
    private BackoffPolicy backoffPolicy;

    private JobService service;

    @BeforeEach
    void setUp() {
        service = new JobService(jobRepository, executionRepository, jobQueue, backoffPolicy, 30_000);
    }

    /** Job has no setters on purpose, so tests set the fields they care about directly. */
    private Job job(int retryCount, int maxRetries) {
        Job job = new Job("SLEEP", "x", 5, Instant.now(), maxRetries);
        ReflectionTestUtils.setField(job, "id", UUID.randomUUID());
        ReflectionTestUtils.setField(job, "retryCount", retryCount);
        ReflectionTestUtils.setField(job, "currentAttempt", 1);
        ReflectionTestUtils.setField(job, "leaseOwner", "worker-a");
        return job;
    }

    // ---------- recordFailure ----------

    @Test
    void transientFailureWithRetriesLeft_schedulesARetry() {
        Job job = job(1, 3);
        when(backoffPolicy.delayForRetry(2)).thenReturn(Duration.ofSeconds(2));
        when(jobRepository.scheduleRetry(any(), any(), any(), anyInt(), any(), any(), any())).thenReturn(1);

        FailureResult result = service.recordFailure(job, 1, "boom", true);

        assertThat(result.status()).isEqualTo(JobStatus.PENDING);
        assertThat(result.nextRunAt()).isNotNull();
        verify(executionRepository).finish(eq(job.getId()), eq(1), eq("RETRY"), any(), any());
        verify(jobRepository, never()).markFailed(any(), any(), any(), anyInt(), any(), any());
    }

    @Test
    void failureWhenRetriesAreExhausted_movesTheJobToDead() {
        Job job = job(3, 3);
        when(jobRepository.markFailed(any(), any(), any(), anyInt(), any(), any())).thenReturn(1);

        FailureResult result = service.recordFailure(job, 4, "boom", true);

        assertThat(result.status()).isEqualTo(JobStatus.DEAD);
        verify(executionRepository).finish(eq(job.getId()), eq(4), eq("DEAD"), any(), any());
        verify(jobRepository, never()).scheduleRetry(any(), any(), any(), anyInt(), any(), any(), any());
    }

    @Test
    void permanentFailure_isNeverRetriedEvenWithRetriesLeft() {
        Job job = job(0, 3);
        when(jobRepository.markFailed(any(), any(), any(), anyInt(), any(), any())).thenReturn(1);

        FailureResult result = service.recordFailure(job, 1, "bad input", false);

        assertThat(result.status()).isEqualTo(JobStatus.DEAD);
        verify(jobRepository, never()).scheduleRetry(any(), any(), any(), anyInt(), any(), any(), any());
    }

    @Test
    void failureReportedByAWorkerThatLostItsLease_doesNotTouchTheHistory() {
        Job job = job(0, 3);
        when(backoffPolicy.delayForRetry(1)).thenReturn(Duration.ofSeconds(1));
        when(jobRepository.scheduleRetry(any(), any(), any(), anyInt(), any(), any(), any())).thenReturn(0);

        service.recordFailure(job, 1, "boom", true);

        verify(executionRepository, never()).finish(any(), anyInt(), any(), any(), any());
    }

    // ---------- recoverAbandoned ----------

    @Test
    void abandonedJobWithRetriesLeft_isRetriedAndItsAttemptMarkedAbandoned() {
        Job job = job(0, 3);
        when(backoffPolicy.delayForRetry(1)).thenReturn(Duration.ofSeconds(1));
        when(jobRepository.recoverForRetry(any(), any(), any(), any(), any(), any())).thenReturn(1);

        boolean recovered = service.recoverAbandoned(job);

        assertThat(recovered).isTrue();
        verify(executionRepository).finish(eq(job.getId()), eq(1), eq("ABANDONED"), any(), any());
    }

    @Test
    void abandonedJobWithNoRetriesLeft_goesToDead() {
        Job job = job(3, 3);
        when(jobRepository.recoverAsDead(any(), any(), any(), any(), any())).thenReturn(1);

        boolean recovered = service.recoverAbandoned(job);

        assertThat(recovered).isTrue();
        verify(jobRepository, never()).recoverForRetry(any(), any(), any(), any(), any(), any());
    }

    @Test
    void whenAnotherSweeperWinsTheRace_nothingIsWritten() {
        Job job = job(0, 3);
        when(backoffPolicy.delayForRetry(1)).thenReturn(Duration.ofSeconds(1));
        when(jobRepository.recoverForRetry(any(), any(), any(), any(), any(), any())).thenReturn(0);

        boolean recovered = service.recoverAbandoned(job);

        assertThat(recovered).isFalse();
        verify(executionRepository, never()).finish(any(), anyInt(), any(), any(), any());
    }
}