package com.jobengine.job_engine.job;

public class InvalidIdempotencyKeyException extends RuntimeException {

    public InvalidIdempotencyKeyException() {
        super("Idempotency-Key must be between 1 and 100 characters");
    }
}