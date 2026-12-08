package com.jobengine.job_engine.worker;

public class PermanentJobException extends RuntimeException {

    public PermanentJobException(String message) {
        super(message);
    }
}