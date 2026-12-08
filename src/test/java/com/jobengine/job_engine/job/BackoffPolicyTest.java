package com.jobengine.job_engine.job;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class BackoffPolicyTest {

    private final BackoffPolicy policy = new BackoffPolicy(1000, 60000);

    @Test
    void delayGrowsExponentiallyWithinJitterBounds() {
        long[] expectedMax = {1000, 2000, 4000, 8000};
        for (int i = 0; i < expectedMax.length; i++) {
            for (int run = 0; run < 200; run++) {
                long millis = policy.delayForRetry(i + 1).toMillis();
                assertThat(millis).isBetween(expectedMax[i] / 2, expectedMax[i]);
            }
        }
    }

    @Test
    void delayIsCappedAtTheMaximum() {
        for (int retry = 10; retry <= 40; retry++) {
            assertThat(policy.delayForRetry(retry).toMillis()).isBetween(30000L, 60000L);
        }
    }
}