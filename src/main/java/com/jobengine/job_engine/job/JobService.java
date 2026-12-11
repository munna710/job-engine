package com.jobengine.job_engine.job;

import com.jobengine.job_engine.queue.RedisJobQueue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.dao.DataIntegrityViolationException;


import java.time.Duration;
import java.util.*;

import org.springframework.beans.factory.annotation.Value;


import java.time.Instant;

@Service
public class JobService {

    private static final Logger log = LoggerFactory.getLogger(JobService.class);


    private final JobRepository jobRepository;
    private final JobExecutionRepository jobExecutionRepository;
    private final RedisJobQueue jobQueue;
    private final BackoffPolicy backoffPolicy;
    private final Duration leaseDuration;

    public JobService(JobRepository jobRepository,
                      JobExecutionRepository jobExecutionRepository,
                      RedisJobQueue jobQueue,
                      BackoffPolicy backoffPolicy, @Value("${jobengine.lease.duration-ms:30000}") long leaseMillis) {
        this.jobRepository = jobRepository;
        this.jobExecutionRepository = jobExecutionRepository;
        this.jobQueue = jobQueue;
        this.backoffPolicy = backoffPolicy;
        this.leaseDuration = Duration.ofMillis(leaseMillis);
    }

    @Transactional
    public Job createJob(JobRequest request) {
        return jobRepository.save(buildJob(request, null));
    }

    // Deliberately NOT @Transactional: the insert must commit (or fail) on its own,
    // so we can catch a duplicate-key error and then read the winner's row.
    public SubmissionResult submitJob(JobRequest request, String idempotencyKey) {
        if (idempotencyKey == null) {
            return new SubmissionResult(jobRepository.save(buildJob(request, null)), true);
        }
        if (idempotencyKey.isBlank() || idempotencyKey.length() > 100) {
            throw new InvalidIdempotencyKeyException();
        }

        Optional<Job> existing = jobRepository.findByIdempotencyKey(idempotencyKey);
        if (existing.isPresent()) {
            return replay(existing.get(), request, idempotencyKey);
        }

        try {
            Job saved = jobRepository.saveAndFlush(buildJob(request, idempotencyKey));
            return new SubmissionResult(saved, true);
        } catch (DataIntegrityViolationException ex) {
            // Another request with the same key inserted first. Return its job.
            Job winner = jobRepository.findByIdempotencyKey(idempotencyKey)
                    .orElseThrow(() -> ex);
            return replay(winner, request, idempotencyKey);
        }
    }

    private SubmissionResult replay(Job existing, JobRequest request, String idempotencyKey) {
        boolean sameRequest = Objects.equals(existing.getJobType(), request.jobType())
                && Objects.equals(existing.getPayload(), request.payload());
        if (!sameRequest) {
            throw new IdempotencyKeyConflictException(idempotencyKey);
        }
        return new SubmissionResult(existing, false);
    }

    private Job buildJob(JobRequest request, String idempotencyKey) {
        int priority = request.priority() != null
                ? request.priority() : JobRequest.DEFAULT_PRIORITY;
        int maxRetries = request.maxRetries() != null
                ? request.maxRetries() : JobRequest.DEFAULT_MAX_RETRIES;
        Instant scheduledAt = request.scheduledAt() != null
                ? request.scheduledAt() : Instant.now();
        return new Job(request.jobType(), request.payload(), priority,
                scheduledAt, maxRetries, idempotencyKey);
    }

    @Transactional(readOnly = true)
    public Job getJob(UUID id) {
        return jobRepository.findById(id)
                .orElseThrow(() -> new JobNotFoundException(id));
    }

    @Transactional(readOnly = true)
    public List<Job> listJobs(JobStatus status, int page, int size) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 100);
        Pageable pageable = PageRequest.of(safePage, safeSize, Sort.by(Sort.Direction.DESC, "createdAt"));

        Page<Job> result = (status == null)
                ? jobRepository.findAll(pageable)
                : jobRepository.findByStatus(status, pageable);
        return result.getContent();
    }

    @Transactional
    public Job cancelJob(UUID id) {
        Job existing = getJob(id); // throws 404 if missing
        if (existing.getStatus() == JobStatus.CANCELLED) {
            return existing; // already cancelled: idempotent
        }

        int updated = jobRepository.updateStatusIfCurrentIn(
                id,
                JobStatus.CANCELLED,
                List.of(JobStatus.PENDING, JobStatus.QUEUED),
                Instant.now());

        Job latest = getJob(id);
        if (updated == 0 && latest.getStatus() != JobStatus.CANCELLED) {
            throw new JobNotCancellableException(id, latest.getStatus());
        }

        if (updated == 1) {
            removeFromQueueBestEffort(id);
        }
        return latest;
    }

    @Transactional
    public boolean markQueued(UUID jobId) {
        int updated = jobRepository.updateStatusIfCurrentIn(
                jobId,
                JobStatus.QUEUED,
                List.of(JobStatus.PENDING),
                Instant.now());
        return updated == 1;
    }

    @Transactional
    public boolean markPending(UUID jobId) {
        int updated = jobRepository.updateStatusIfCurrentIn(
                jobId,
                JobStatus.PENDING,
                List.of(JobStatus.QUEUED),
                Instant.now());
        return updated == 1;
    }

    private void removeFromQueueBestEffort(UUID jobId) {
        try {
            jobQueue.remove(jobId);
        } catch (RuntimeException ex) {
            log.warn("Could not remove cancelled job {} from Redis; workers will skip it at claim time", jobId, ex);
        }
    }

    @Transactional
    public Optional<Claim> claim(UUID jobId, String workerId, String threadName) {
        Instant now = Instant.now();
        int attempt = (int) jobExecutionRepository.countByJobId(jobId) + 1;
        int updated = jobRepository.claimWithLease(jobId, JobStatus.RUNNING, JobStatus.QUEUED,
                workerId, now.plus(leaseDuration), attempt, now);
        if (updated == 0) {
            return Optional.empty(); // cancelled, already taken, or a ghost ID
        }
        Job job = jobRepository.findById(jobId).orElseThrow(() -> new JobNotFoundException(jobId));
        jobExecutionRepository.save(new JobExecution(jobId, attempt, workerId + "/" + threadName));
        return Optional.of(new Claim(job, attempt));
    }

    @Transactional
    public boolean markCompleted(UUID jobId, int attempt) {
        Instant now = Instant.now();
        boolean updated = jobRepository.completeAttempt(
                jobId, JobStatus.COMPLETED, JobStatus.RUNNING, attempt, now) == 1;
        if (updated) {
            jobExecutionRepository.finish(jobId, attempt, "SUCCESS", null, now);
        } else {
            log.warn("Job {} attempt {} finished, but it no longer owns the job (lease lost); result ignored",
                    jobId, attempt);
        }
        return updated;
    }

    @Transactional
    public FailureResult recordFailure(Job job, int attempt, String error, boolean retryable) {
        Instant now = Instant.now();
        String shortError = truncate(error);
        boolean canRetry = retryable && job.getRetryCount() < job.getMaxRetries();

        if (canRetry) {
            Instant nextRunAt = now.plus(backoffPolicy.delayForRetry(job.getRetryCount() + 1));
            int updated = jobRepository.scheduleRetry(job.getId(), JobStatus.PENDING, JobStatus.RUNNING,
                    attempt, nextRunAt, shortError, now);
            if (updated == 1) {
                jobExecutionRepository.finish(job.getId(), attempt, "RETRY", shortError, now);
            }
            return new FailureResult(JobStatus.PENDING, nextRunAt);
        }

        int updated = jobRepository.markFailed(job.getId(), JobStatus.DEAD, JobStatus.RUNNING,
                attempt, shortError, now);
        if (updated == 1) {
            jobExecutionRepository.finish(job.getId(), attempt, "DEAD", shortError, now);
        }
        return new FailureResult(JobStatus.DEAD, null);
    }

    @Transactional
    public int renewLeases(String workerId) {
        return jobRepository.renewLeases(workerId, JobStatus.RUNNING, Instant.now().plus(leaseDuration));
    }

    /** Returns true if this call recovered the job (another sweeper may have beaten us to it). */
    @Transactional
    public boolean recoverAbandoned(Job job) {
        Instant now = Instant.now();
        String error = "Lease expired: worker " + job.getLeaseOwner() + " stopped renewing it";
        boolean canRetry = job.getRetryCount() < job.getMaxRetries();

        int updated;
        if (canRetry) {
            Instant nextRunAt = now.plus(backoffPolicy.delayForRetry(job.getRetryCount() + 1));
            updated = jobRepository.recoverForRetry(
                    job.getId(), JobStatus.PENDING, JobStatus.RUNNING, nextRunAt, error, now);
        } else {
            updated = jobRepository.recoverAsDead(
                    job.getId(), JobStatus.DEAD, JobStatus.RUNNING, error, now);
        }
        if (updated == 1) {
            jobExecutionRepository.finish(job.getId(), job.getCurrentAttempt(), "ABANDONED", error, now);
        }
        return updated == 1;
    }

    @Transactional(readOnly = true)
    public List<JobExecution> listExecutions(UUID jobId) {
        getJob(jobId); // 404 if the job doesn't exist
        return jobExecutionRepository.findByJobIdOrderByAttemptAsc(jobId);
    }

    @Transactional
    public Job requeue(UUID jobId, int extraRetries) {
        getJob(jobId); // 404 if missing
        int updated = jobRepository.requeueDead(
                jobId, JobStatus.PENDING, JobStatus.DEAD, Instant.now(), extraRetries);
        if (updated == 0) {
            throw new JobNotRequeueableException(jobId, getJob(jobId).getStatus());
        }
        return getJob(jobId);
    }

    private static String truncate(String text) {
        if (text == null) {
            return null;
        }
        return text.length() <= 1000 ? text : text.substring(0, 1000);
    }

    @Transactional
    public List<Job> claimBatchForQueueing(int batchSize) {
        return jobRepository.claimEligibleBatch(Instant.now(), batchSize);
    }

    @Transactional(readOnly = true)
    public Map<JobStatus, Long> countByStatus() {
        Map<JobStatus, Long> counts = new EnumMap<>(JobStatus.class);
        for (JobStatus status : JobStatus.values()) {
            counts.put(status, 0L); // statuses with no jobs still appear, as 0
        }
        for (StatusCount row : jobRepository.countGroupedByStatus()) {
            counts.put(row.status(), row.count());
        }
        return counts;
    }

}