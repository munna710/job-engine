package com.jobengine.job_engine.worker;

public interface JobHandler {

    String jobType();

    void handle(JobContext context) throws Exception;
}