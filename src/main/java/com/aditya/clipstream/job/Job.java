package com.aditya.clipstream.job;

import jakarta.persistence.*;

import java.time.Instant;

@Entity
@Table(name = "jobs")
public class Job {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(nullable = false)
    private String title;

    @Column(name = "source_file", nullable = false)
    private String sourceFile;

    @Column(nullable = false, length = 64)
    private String sha256;

    @Column(name = "duration_seconds")
    private Double durationSeconds;

    @Column(name = "clip_count", nullable = false)
    private int clipCount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private JobStatus status;

    @Column(nullable = false)
    private int progress;

    @Column(name = "stage_message")
    private String stageMessage;

    @Column(length = 1000)
    private String error;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** Optimistic locking: the API (cancel/retry) and the pipeline can't silently overwrite each other. */
    @Version
    private long version;

    protected Job() {}

    public Job(Long userId, String title, String sourceFile, String sha256, double durationSeconds,
               int clipCount, Instant now) {
        this.userId = userId;
        this.title = title;
        this.sourceFile = sourceFile;
        this.sha256 = sha256;
        this.durationSeconds = durationSeconds;
        this.clipCount = clipCount;
        this.status = JobStatus.QUEUED;
        this.stageMessage = "Waiting in queue";
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void transitionTo(JobStatus next, String message, Instant now) {
        if (!status.canTransitionTo(next)) {
            throw new IllegalStateException("Illegal job transition " + status + " -> " + next);
        }
        if (next == JobStatus.QUEUED) {
            attempts++;
            error = null;
        }
        if (next == JobStatus.COMPLETED) progress = 100;
        status = next;
        stageMessage = message;
        updatedAt = now;
    }

    public void fail(String error, Instant now) {
        transitionTo(JobStatus.FAILED, "Failed", now);
        this.error = error == null ? "Unknown error" : error.substring(0, Math.min(error.length(), 1000));
    }

    public void reportProgress(int percent, String message, Instant now) {
        this.progress = Math.clamp(percent, 0, 100);
        if (message != null) this.stageMessage = message;
        this.updatedAt = now;
    }

    public Long getId() { return id; }
    public Long getUserId() { return userId; }
    public String getTitle() { return title; }
    public String getSourceFile() { return sourceFile; }
    public String getSha256() { return sha256; }
    public Double getDurationSeconds() { return durationSeconds; }
    public int getClipCount() { return clipCount; }
    public JobStatus getStatus() { return status; }
    public int getProgress() { return progress; }
    public String getStageMessage() { return stageMessage; }
    public String getError() { return error; }
    public int getAttempts() { return attempts; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
