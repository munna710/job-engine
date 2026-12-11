package com.jobengine.job_engine.queue;

import com.jobengine.job_engine.job.Job;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.data.redis.core.ZSetOperations;
import java.util.Optional;

import java.util.UUID;

@Component
public class RedisJobQueue {

    public static final String QUEUE_KEY = "jobengine:queue:ready";

    private static final long MAX_PRIORITY = 10;
    private static final long PRIORITY_WEIGHT = 10_000_000_000_000L; // 10^13

    private final StringRedisTemplate redis;

    public RedisJobQueue(StringRedisTemplate redis) {
        this.redis = redis;
    }

    public void enqueue(Job job) {
        redis.opsForZSet().add(QUEUE_KEY, job.getId().toString(), score(job));
    }

    /** Adds the job only if its ID is not already in the queue. Returns true if it was added. */
    public boolean enqueueIfAbsent(Job job) {
        Boolean added = redis.opsForZSet()
                .addIfAbsent(QUEUE_KEY, job.getId().toString(), score(job));
        return Boolean.TRUE.equals(added);
    }

    public void remove(UUID jobId) {
        redis.opsForZSet().remove(QUEUE_KEY, jobId.toString());
    }

    static double score(Job job) {
        long priorityPart = (MAX_PRIORITY - job.getPriority()) * PRIORITY_WEIGHT;
        long timePart = job.getScheduledAt().toEpochMilli();
        return (double) (priorityPart + timePart);
    }

    public Optional<UUID> dequeue() {
        ZSetOperations.TypedTuple<String> next = redis.opsForZSet().popMin(QUEUE_KEY);
        if (next == null || next.getValue() == null) {
            return Optional.empty();
        }
        return Optional.of(UUID.fromString(next.getValue()));
    }
    public long depth() {
        Long size = redis.opsForZSet().size(QUEUE_KEY);
        return size == null ? 0 : size;
    }
}