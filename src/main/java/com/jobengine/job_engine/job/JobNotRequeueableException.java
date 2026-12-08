package com.jobengine.job_engine.job;

import java.util.UUID;

public class JobNotRequeueableException extends RuntimeException {

    public JobNotRequeueableException(UUID id, JobStatus status) {
        super("Job " + id + " cannot be requeued because it is " + status + " (only DEAD jobs can be requeued)");
    }
}