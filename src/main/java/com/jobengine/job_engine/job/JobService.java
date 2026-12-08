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

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class JobService {

    private static final Logger log = LoggerFactory.getLogger(JobService.class);

    private final JobRepository jobRepository;
    private final RedisJobQueue jobQueue;

    public JobService(JobRepository jobRepository, RedisJobQueue jobQueue) {
        this.jobRepository = jobRepository;
        this.jobQueue = jobQueue;
    }

    @Transactional
    public Job createJob(JobRequest request) {
        int priority = request.priority() != null
                ? request.priority() : JobRequest.DEFAULT_PRIORITY;
        int maxRetries = request.maxRetries() != null
                ? request.maxRetries() : JobRequest.DEFAULT_MAX_RETRIES;
        Instant scheduledAt = request.scheduledAt() != null
                ? request.scheduledAt() : Instant.now();

        Job job = new Job(request.jobType(), request.payload(), priority, scheduledAt, maxRetries);
        return jobRepository.save(job);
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
    public Optional<Job> claimForExecution(UUID jobId) {
        int updated = jobRepository.updateStatusIfCurrentIn(
                jobId,
                JobStatus.RUNNING,
                List.of(JobStatus.QUEUED),
                Instant.now());
        if (updated == 0) {
            return Optional.empty(); // cancelled, already taken, or a ghost ID
        }
        return jobRepository.findById(jobId);
    }

    @Transactional
    public boolean markCompleted(UUID jobId) {
        return jobRepository.updateStatusIfCurrentIn(
                jobId, JobStatus.COMPLETED, List.of(JobStatus.RUNNING), Instant.now()) == 1;
    }

    // Temporary: Phase 7 replaces this with retries and exponential backoff.
    @Transactional
    public boolean markDead(UUID jobId) {
        return jobRepository.updateStatusIfCurrentIn(
                jobId, JobStatus.DEAD, List.of(JobStatus.RUNNING), Instant.now()) == 1;
    }

    @Transactional
    public List<Job> claimBatchForQueueing(int batchSize) {
        return jobRepository.claimEligibleBatch(Instant.now(), batchSize);
    }
}