package com.jobengine.job_engine.worker;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

public interface WorkerNodeRepository extends JpaRepository<WorkerNode, String> {

    List<WorkerNode> findTop100ByOrderByStartedAtDesc();

    @Modifying(clearAutomatically = true)
    @Query("UPDATE WorkerNode w SET w.lastHeartbeatAt = :now WHERE w.id = :id AND w.status = 'ACTIVE'")
    int heartbeat(@Param("id") String id, @Param("now") Instant now);

    @Modifying(clearAutomatically = true)
    @Query("UPDATE WorkerNode w SET w.status = 'STOPPED', w.lastHeartbeatAt = :now WHERE w.id = :id")
    int markStopped(@Param("id") String id, @Param("now") Instant now);
}