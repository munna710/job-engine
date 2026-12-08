package com.jobengine.job_engine.worker;

import org.springframework.stereotype.Component;

@Component
public class SleepJobHandler implements JobHandler {

    private static final long DEFAULT_MILLIS = 1000;
    private static final long MAX_MILLIS = 60_000;

    @Override
    public String jobType() {
        return "SLEEP";
    }

    @Override
    public void handle(JobContext context) throws InterruptedException {
        Thread.sleep(parseMillis(context.payload()));
    }

    private long parseMillis(String payload) {
        if (payload == null || payload.isBlank()) {
            return DEFAULT_MILLIS;
        }
        try {
            return Math.min(Long.parseLong(payload.trim()), MAX_MILLIS);
        } catch (NumberFormatException ex) {
            return DEFAULT_MILLIS;
        }
    }
}