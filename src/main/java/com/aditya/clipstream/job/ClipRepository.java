package com.aditya.clipstream.job;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ClipRepository extends JpaRepository<Clip, Long> {

    List<Clip> findByJobIdOrderByRankAsc(Long jobId);

    Optional<Clip> findByIdAndJobId(Long id, Long jobId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from Clip c where c.jobId = :jobId")
    void deleteByJobId(@Param("jobId") Long jobId);
}
