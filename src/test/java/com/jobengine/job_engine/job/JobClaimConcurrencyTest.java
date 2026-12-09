package com.jobengine.job_engine.job;

import com.jobengine.job_engine.TestcontainersConfiguration;
import com.jobengine.job_engine.queue.RedisJobQueue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.*;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class JobClaimConcurrencyTest {

    @Autowired
    private JobService jobService;
    @Autowired
    private JobRepository jobRepository;
    @Autowired
    private RedisJobQueue jobQueue;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private StringRedisTemplate redis;

    @BeforeEach
    void cleanUp() {
        jobRepository.deleteAll();
        redis.delete(RedisJobQueue.QUEUE_KEY);
    }

    private List<UUID> createQueuedJobs(int count) {
        List<UUID> ids = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            Job job = jobService.createJob(new JobRequest("SLEEP", "10", 5, null, 3));
            jobService.markQueued(job.getId());
            ids.add(job.getId());
        }
        return ids;
    }

    @Test
    void naiveReadThenWriteClaim_letsTwoThreadsClaimTheSameJob() throws Exception {
        UUID jobId = createQueuedJobs(1).get(0);
        CyclicBarrier bothHaveRead = new CyclicBarrier(2);
        ExecutorService pool = Executors.newFixedThreadPool(2);

        Callable<Boolean> naiveClaim = () -> {
            String status = jdbc.queryForObject(
                    "SELECT status FROM jobs WHERE id = ?", String.class, jobId);
            bothHaveRead.await(5, TimeUnit.SECONDS); // force both to read before either writes
            if (!"QUEUED".equals(status)) {
                return false;
            }
            return jdbc.update("UPDATE jobs SET status = 'RUNNING' WHERE id = ?", jobId) == 1;
        };

        Future<Boolean> first = pool.submit(naiveClaim);
        Future<Boolean> second = pool.submit(naiveClaim);
        int winners = (first.get() ? 1 : 0) + (second.get() ? 1 : 0);
        pool.shutdown();

        assertThat(winners).as("THE BUG: both threads think they claimed the job").isEqualTo(2);
    }

    @Test
    void safeClaim_eachJobIsClaimedExactlyOnce_underContention() throws Exception {
        List<UUID> ids = createQueuedJobs(20);
        int threads = 8;
        Map<UUID, AtomicInteger> claimCounts = new ConcurrentHashMap<>();
        ids.forEach(id -> claimCounts.put(id, new AtomicInteger()));

        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch startTogether = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        for (int t = 0; t < threads; t++) {
            futures.add(pool.submit(() -> {
                startTogether.await();
                for (UUID id : ids) {
                    if (jobService.claim(id, "test-worker", "test-thread").isPresent()) {
                        claimCounts.get(id).incrementAndGet();
                    }
                }
                return null;
            }));
        }
        startTogether.countDown();
        for (Future<?> future : futures) {
            future.get(30, TimeUnit.SECONDS);
        }
        pool.shutdown();

        claimCounts.forEach((id, count) ->
                assertThat(count.get()).as("claims of job %s", id).isEqualTo(1));
        Integer running = jdbc.queryForObject(
                "SELECT count(*) FROM jobs WHERE status = 'RUNNING'", Integer.class);
        assertThat(running).isEqualTo(20);
    }

    @Test
    void redisDequeue_neverHandsTheSameIdToTwoThreads() throws Exception {
        List<UUID> ids = createQueuedJobs(50);
        for (UUID id : ids) {
            jobQueue.enqueue(jobService.getJob(id));
        }

        Set<UUID> seen = ConcurrentHashMap.newKeySet();
        AtomicInteger duplicates = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(8);
        CountDownLatch startTogether = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        for (int t = 0; t < 8; t++) {
            futures.add(pool.submit(() -> {
                startTogether.await();
                Optional<UUID> next;
                while ((next = jobQueue.dequeue()).isPresent()) {
                    if (!seen.add(next.get())) {
                        duplicates.incrementAndGet();
                    }
                }
                return null;
            }));
        }
        startTogether.countDown();
        for (Future<?> future : futures) {
            future.get(30, TimeUnit.SECONDS);
        }
        pool.shutdown();

        assertThat(duplicates.get()).isZero();
        assertThat(seen).containsExactlyInAnyOrderElementsOf(ids);
    }

    @Test
    void claimBatch_picksHighestPriorityJobsFirst() {
        for (int priority = 1; priority <= 10; priority++) {
            jobService.createJob(new JobRequest("SLEEP", "10", priority, null, 3));
        }

        List<Job> batch = jobService.claimBatchForQueueing(3);

        assertThat(batch).extracting(Job::getPriority).containsExactlyInAnyOrder(10, 9, 8);
        assertThat(batch).extracting(Job::getStatus).containsOnly(JobStatus.QUEUED);
    }

    @Test
    void claimBatch_skipLocked_givesEachJobToExactlyOneScheduler() throws Exception {
        for (int i = 0; i < 100; i++) {
            jobService.createJob(new JobRequest("SLEEP", "10", 1 + (i % 10), null, 3));
        }

        Set<UUID> claimedIds = ConcurrentHashMap.newKeySet();
        AtomicInteger duplicates = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(8);
        CountDownLatch startTogether = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        for (int t = 0; t < 8; t++) {
            futures.add(pool.submit(() -> {
                startTogether.await();
                while (true) {
                    List<Job> batch = jobService.claimBatchForQueueing(5);
                    if (batch.isEmpty()) {
                        return null;
                    }
                    for (Job job : batch) {
                        if (!claimedIds.add(job.getId())) {
                            duplicates.incrementAndGet();
                        }
                    }
                }
            }));
        }
        startTogether.countDown();
        for (Future<?> future : futures) {
            future.get(30, TimeUnit.SECONDS);
        }
        pool.shutdown();

        assertThat(duplicates.get()).isZero();
        assertThat(claimedIds).hasSize(100);
        Integer queued = jdbc.queryForObject(
                "SELECT count(*) FROM jobs WHERE status = 'QUEUED'", Integer.class);
        assertThat(queued).isEqualTo(100);
    }

    @Test
    void sameIdempotencyKey_fromManyThreads_createsExactlyOneJob() throws Exception {
        JobRequest request = new JobRequest("SEND_EMAIL", "welcome", 5, null, 3);
        ExecutorService pool = Executors.newFixedThreadPool(8);
        CountDownLatch startTogether = new CountDownLatch(1);
        List<Future<SubmissionResult>> futures = new ArrayList<>();
        for (int t = 0; t < 8; t++) {
            futures.add(pool.submit(() -> {
                startTogether.await();
                return jobService.submitJob(request, "order-42-welcome-email");
            }));
        }
        startTogether.countDown();

        Set<UUID> ids = new HashSet<>();
        int created = 0;
        for (Future<SubmissionResult> future : futures) {
            SubmissionResult result = future.get(30, TimeUnit.SECONDS);
            ids.add(result.job().getId());
            if (result.created()) {
                created++;
            }
        }
        pool.shutdown();

        assertThat(ids).hasSize(1);
        assertThat(created).isEqualTo(1);
        Integer rows = jdbc.queryForObject("SELECT count(*) FROM jobs", Integer.class);
        assertThat(rows).isEqualTo(1);
    }

    @Test
    void sameKeyWithDifferentPayload_isRejected() {
        jobService.submitJob(new JobRequest("SEND_EMAIL", "welcome", 5, null, 3), "key-1");

        assertThatThrownBy(() ->
                jobService.submitJob(new JobRequest("SEND_EMAIL", "DIFFERENT", 5, null, 3), "key-1"))
                .isInstanceOf(IdempotencyKeyConflictException.class);
    }
}