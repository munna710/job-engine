package com.jobengine.job_engine.job;

public record Claim(Job job, int attempt) {
}