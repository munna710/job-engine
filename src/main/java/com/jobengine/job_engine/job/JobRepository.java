package com.jobengine.job_engine.job;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.UUID;

public interface JobRepository extends JpaRepository<Job, UUID> {

    Page<Job> findByStatus(JobStatus status, Pageable pageable);

    @Modifying(clearAutomatically = true)
    @Query("UPDATE Job j SET j.status = :newStatus, j.updatedAt = :now "
            + "WHERE j.id = :id AND j.status IN :allowedCurrent")
    int updateStatusIfCurrentIn(@Param("id") UUID id,
                                @Param("newStatus") JobStatus newStatus,
                                @Param("allowedCurrent") Collection<JobStatus> allowedCurrent,
                                @Param("now") Instant now);
}