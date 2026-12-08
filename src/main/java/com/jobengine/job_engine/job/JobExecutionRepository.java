package com.jobengine.job_engine.job;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface JobExecutionRepository extends JpaRepository<JobExecution, UUID> {

    long countByJobId(UUID jobId);

    List<JobExecution> findByJobIdOrderByAttemptAsc(UUID jobId);

    @Modifying(clearAutomatically = true)
    @Query("UPDATE JobExecution e SET e.outcome = :outcome, e.finishedAt = :now, e.error = :error "
            + "WHERE e.jobId = :jobId AND e.attempt = :attempt AND e.outcome = 'RUNNING'")
    int finish(@Param("jobId") UUID jobId,
               @Param("attempt") int attempt,
               @Param("outcome") String outcome,
               @Param("error") String error,
               @Param("now") Instant now);
}