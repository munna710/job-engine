package com.jobengine.job_engine.worker;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "workers")
public class WorkerNode {

    @Id
    @Column(length = 100)
    private String id;

    @Column(nullable = false)
    private String host;

    @Column(nullable = false)
    private int threads;

    @Column(nullable = false, length = 20)
    private String status;

    @Column(name = "started_at", nullable = false)
    private Instant startedAt;

    @Column(name = "last_heartbeat_at", nullable = false)
    private Instant lastHeartbeatAt;

    protected WorkerNode() {
    }

    public WorkerNode(String id, String host, int threads) {
        this.id = id;
        this.host = host;
        this.threads = threads;
        this.status = "ACTIVE";
        Instant now = Instant.now();
        this.startedAt = now;
        this.lastHeartbeatAt = now;
    }

    public String getId() {
        return id;
    }

    public String getHost() {
        return host;
    }

    public int getThreads() {
        return threads;
    }

    public String getStatus() {
        return status;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public Instant getLastHeartbeatAt() {
        return lastHeartbeatAt;
    }
}
