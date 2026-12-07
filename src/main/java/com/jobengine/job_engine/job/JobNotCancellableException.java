package com.jobengine.job_engine.job;

import java.util.UUID;

public class JobNotCancellableException extends RuntimeException {

    public JobNotCancellableException(UUID id, JobStatus status) {
        super("Job " + id + " cannot be cancelled because it is " + status);
    }
}