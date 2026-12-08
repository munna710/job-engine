package com.jobengine.job_engine.worker;

import org.springframework.stereotype.Component;

/**
 * Demo handler. Payload "2" = fail the first 2 attempts, then succeed.
 * Payload "permanent" = fail in a way that must not be retried.
 */
@Component
public class FlakyJobHandler implements JobHandler {

    @Override
    public String jobType() {
        return "FLAKY";
    }

    @Override
    public void handle(JobContext context) {
        String payload = context.payload() == null ? "1" : context.payload().trim();
        if ("permanent".equalsIgnoreCase(payload)) {
            throw new PermanentJobException("Bad input: retrying will not help");
        }
        int failTimes = parse(payload);
        if (context.attempt() <= failTimes) {
            throw new IllegalStateException("Simulated failure on attempt " + context.attempt());
        }
    }

    private int parse(String payload) {
        try {
            return Integer.parseInt(payload);
        } catch (NumberFormatException ex) {
            return 1;
        }
    }
}