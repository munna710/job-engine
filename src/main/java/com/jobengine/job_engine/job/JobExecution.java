package com.jobengine.job_engine.job;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "job_executions")
public class JobExecution {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "job_id", nullable = false, updatable = false)
    private UUID jobId;

    @Column(nullable = false, updatable = false)
    private int attempt;

    @Column(name = "worker_id", nullable = false, length = 100, updatable = false)
    private String workerId;

    @Column(name = "started_at", nullable = false, updatable = false)
    private Instant startedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    @Column(nullable = false, length = 20)
    private String outcome;

    @Column(columnDefinition = "TEXT")
    private String error;

    protected JobExecution() {
    }

    public JobExecution(UUID jobId, int attempt, String workerId) {
        this.jobId = jobId;
        this.attempt = attempt;
        this.workerId = workerId;
        this.startedAt = Instant.now();
        this.outcome = "RUNNING";
    }

    public UUID getId() { return id; }
    public UUID getJobId() { return jobId; }
    public int getAttempt() { return attempt; }
    public String getWorkerId() { return workerId; }
    public Instant getStartedAt() { return startedAt; }
    public Instant getFinishedAt() { return finishedAt; }
    public String getOutcome() { return outcome; }
    public String getError() { return error; }
}