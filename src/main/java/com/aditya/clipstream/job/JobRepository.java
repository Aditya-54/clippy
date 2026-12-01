package com.aditya.clipstream.job;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface JobRepository extends JpaRepository<Job, Long> {

    List<Job> findByUserIdOrderByCreatedAtDesc(Long userId);

    Optional<Job> findByIdAndUserId(Long id, Long userId);

    List<Job> findByStatusIn(Collection<JobStatus> statuses);

    /** Dedup: the same file uploaded again by the same user reuses the existing job. */
    Optional<Job> findFirstByUserIdAndSha256AndStatusNotInOrderByCreatedAtDesc(
            Long userId, String sha256, Collection<JobStatus> excluded);

    @Query("select coalesce(sum(j.durationSeconds), 0) from Job j where j.userId = :userId and j.createdAt >= :since")
    double sumDurationSince(@Param("userId") Long userId, @Param("since") Instant since);

    /** Monotonic, stage-guarded progress update; deliberately does not bump @Version. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update Job j
               set j.progress = :percent, j.stageMessage = coalesce(:message, j.stageMessage), j.updatedAt = :now
             where j.id = :jobId and j.status = :stage and j.progress < :percent
            """)
    int bumpProgress(@Param("jobId") Long jobId, @Param("stage") JobStatus stage, @Param("percent") int percent,
                     @Param("message") String message, @Param("now") Instant now);
}
