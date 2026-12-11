package com.jobengine.job_engine.job;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.domain.Pageable;
import java.util.List;

import java.time.Instant;
import java.util.Collection;
import java.util.Optional;
import java.util.UUID;


public interface JobRepository extends JpaRepository<Job, UUID> {

    Page<Job> findByStatus(JobStatus status, Pageable pageable);

    @Modifying(clearAutomatically = true)
    @Query("UPDATE Job j SET j.status = :newStatus, j.leaseOwner = null, j.leaseExpiresAt = null, "
            + "j.updatedAt = :now WHERE j.id = :id AND j.status IN :allowedCurrent")
    int updateStatusIfCurrentIn(@Param("id") UUID id,
                                @Param("newStatus") JobStatus newStatus,
                                @Param("allowedCurrent") Collection<JobStatus> allowedCurrent,
                                @Param("now") Instant now);

    @Query("SELECT j FROM Job j "
            + "WHERE j.status = :status AND j.scheduledAt <= :now "
            + "ORDER BY j.priority DESC, j.scheduledAt ASC")
    List<Job> findEligible(@Param("status") JobStatus status,
                           @Param("now") Instant now,
                           Pageable pageable);

    @Query("SELECT j FROM Job j "
            + "WHERE j.status = :status AND j.updatedAt < :cutoff "
            + "ORDER BY j.updatedAt ASC")
    List<Job> findStaleByStatus(@Param("status") JobStatus status,
                                @Param("cutoff") Instant cutoff,
                                Pageable pageable);

    @Query(value = """
            UPDATE jobs
               SET status = 'QUEUED', updated_at = :now
             WHERE id IN (
                   SELECT id FROM jobs
                    WHERE status = 'PENDING' AND scheduled_at <= :now
                    ORDER BY priority DESC, scheduled_at ASC
                    LIMIT :batchSize
                    FOR UPDATE SKIP LOCKED)
            RETURNING *
            """, nativeQuery = true)
    List<Job> claimEligibleBatch(@Param("now") Instant now, @Param("batchSize") int batchSize);

    Optional<Job> findByIdempotencyKey(String idempotencyKey);

    @Modifying(clearAutomatically = true)
    @Query("UPDATE Job j SET j.status = :newStatus, j.retryCount = j.retryCount + 1, "
            + "j.scheduledAt = :scheduledAt, j.lastError = :error, "
            + "j.leaseOwner = null, j.leaseExpiresAt = null, j.updatedAt = :now "
            + "WHERE j.id = :id AND j.status = :expected AND j.currentAttempt = :attempt")
    int scheduleRetry(@Param("id") UUID id,
                      @Param("newStatus") JobStatus newStatus,
                      @Param("expected") JobStatus expected,
                      @Param("attempt") int attempt,
                      @Param("scheduledAt") Instant scheduledAt,
                      @Param("error") String error,
                      @Param("now") Instant now);

    @Modifying(clearAutomatically = true)
    @Query("UPDATE Job j SET j.status = :newStatus, j.lastError = :error, "
            + "j.leaseOwner = null, j.leaseExpiresAt = null, j.updatedAt = :now "
            + "WHERE j.id = :id AND j.status = :expected AND j.currentAttempt = :attempt")
    int markFailed(@Param("id") UUID id,
                   @Param("newStatus") JobStatus newStatus,
                   @Param("expected") JobStatus expected,
                   @Param("attempt") int attempt,
                   @Param("error") String error,
                   @Param("now") Instant now);
    @Modifying(clearAutomatically = true)
    @Query("UPDATE Job j SET j.status = :newStatus, j.scheduledAt = :now, "
            + "j.maxRetries = j.retryCount + :extra, j.updatedAt = :now "
            + "WHERE j.id = :id AND j.status = :expected")
    int requeueDead(@Param("id") UUID id,
                    @Param("newStatus") JobStatus newStatus,
                    @Param("expected") JobStatus expected,
                    @Param("now") Instant now,
                    @Param("extra") int extra);

    @Modifying(clearAutomatically = true)
    @Query("UPDATE Job j SET j.status = :newStatus, j.leaseOwner = :owner, j.leaseExpiresAt = :expiresAt, "
            + "j.currentAttempt = :attempt, j.updatedAt = :now "
            + "WHERE j.id = :id AND j.status = :expected")
    int claimWithLease(@Param("id") UUID id,
                       @Param("newStatus") JobStatus newStatus,
                       @Param("expected") JobStatus expected,
                       @Param("owner") String owner,
                       @Param("expiresAt") Instant expiresAt,
                       @Param("attempt") int attempt,
                       @Param("now") Instant now);

    @Modifying(clearAutomatically = true)
    @Query("UPDATE Job j SET j.status = :newStatus, j.leaseOwner = null, j.leaseExpiresAt = null, "
            + "j.updatedAt = :now "
            + "WHERE j.id = :id AND j.status = :expected AND j.currentAttempt = :attempt")
    int completeAttempt(@Param("id") UUID id,
                        @Param("newStatus") JobStatus newStatus,
                        @Param("expected") JobStatus expected,
                        @Param("attempt") int attempt,
                        @Param("now") Instant now);

    @Modifying(clearAutomatically = true)
    @Query("UPDATE Job j SET j.leaseExpiresAt = :expiresAt "
            + "WHERE j.status = :running AND j.leaseOwner = :owner")
    int renewLeases(@Param("owner") String owner,
                    @Param("running") JobStatus running,
                    @Param("expiresAt") Instant expiresAt);

    @Query("SELECT j FROM Job j WHERE j.status = :status AND j.leaseExpiresAt < :now "
            + "ORDER BY j.leaseExpiresAt ASC")
    List<Job> findExpiredLeases(@Param("status") JobStatus status,
                                @Param("now") Instant now,
                                Pageable pageable);

    @Modifying(clearAutomatically = true)
    @Query("UPDATE Job j SET j.status = :newStatus, j.retryCount = j.retryCount + 1, "
            + "j.scheduledAt = :scheduledAt, j.lastError = :error, "
            + "j.leaseOwner = null, j.leaseExpiresAt = null, j.updatedAt = :now "
            + "WHERE j.id = :id AND j.status = :expected AND j.leaseExpiresAt < :now")
    int recoverForRetry(@Param("id") UUID id,
                        @Param("newStatus") JobStatus newStatus,
                        @Param("expected") JobStatus expected,
                        @Param("scheduledAt") Instant scheduledAt,
                        @Param("error") String error,
                        @Param("now") Instant now);

    @Modifying(clearAutomatically = true)
    @Query("UPDATE Job j SET j.status = :newStatus, j.lastError = :error, "
            + "j.leaseOwner = null, j.leaseExpiresAt = null, j.updatedAt = :now "
            + "WHERE j.id = :id AND j.status = :expected AND j.leaseExpiresAt < :now")
    int recoverAsDead(@Param("id") UUID id,
                      @Param("newStatus") JobStatus newStatus,
                      @Param("expected") JobStatus expected,
                      @Param("error") String error,
                      @Param("now") Instant now);

    @Query("SELECT new com.jobengine.job_engine.job.StatusCount(j.status, COUNT(j)) "
            + "FROM Job j GROUP BY j.status")
    List<StatusCount> countGroupedByStatus();
}