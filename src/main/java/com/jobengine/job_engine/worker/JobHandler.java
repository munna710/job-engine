package com.jobengine.job_engine.worker;

public interface JobHandler {

    /** The job type this handler is responsible for, e.g. "SLEEP". */
    String jobType();

    void handle(String payload) throws Exception;
}