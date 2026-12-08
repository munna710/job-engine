package com.jobengine.job_engine.job;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;

@Component
public class BackoffPolicy {

    private final long baseDelayMillis;
    private final long maxDelayMillis;

    public BackoffPolicy(@Value("${jobengine.retry.base-delay-ms:1000}") long baseDelayMillis,
                         @Value("${jobengine.retry.max-delay-ms:60000}") long maxDelayMillis) {
        this.baseDelayMillis = baseDelayMillis;
        this.maxDelayMillis = maxDelayMillis;
    }

    /** retryNumber starts at 1 (the first retry). */
    public Duration delayForRetry(int retryNumber) {
        int exponent = Math.min(Math.max(retryNumber - 1, 0), 20); // avoid overflow
        long uncapped = baseDelayMillis * (1L << exponent);
        long capped = Math.min(uncapped, maxDelayMillis);
        long half = capped / 2;
        long jittered = half + ThreadLocalRandom.current().nextLong(half + 1);
        return Duration.ofMillis(jittered);
    }
}