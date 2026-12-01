package com.aditya.clipstream.job;

import jakarta.persistence.*;

@Entity
@Table(name = "clips")
public class Clip {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "job_id", nullable = false)
    private Long jobId;

    @Column(name = "rank_no", nullable = false)
    private int rank;

    @Column(name = "start_seconds", nullable = false)
    private double startSeconds;

    @Column(name = "end_seconds", nullable = false)
    private double endSeconds;

    @Column(nullable = false)
    private double score;

    @Column(nullable = false)
    private String title;

    @Column(nullable = false, length = 4000)
    private String transcript;

    /** Set once the clip's MP4 has been rendered; null while pending. */
    @Column(name = "file_name")
    private String fileName;

    protected Clip() {}

    public Clip(Long jobId, int rank, double startSeconds, double endSeconds, double score, String title, String transcript) {
        this.jobId = jobId;
        this.rank = rank;
        this.startSeconds = startSeconds;
        this.endSeconds = endSeconds;
        this.score = score;
        this.title = title.length() > 255 ? title.substring(0, 255) : title;
        this.transcript = transcript.length() > 4000 ? transcript.substring(0, 4000) : transcript;
    }

    public void markRendered(String fileName) {
        this.fileName = fileName;
    }

    public Long getId() { return id; }
    public Long getJobId() { return jobId; }
    public int getRank() { return rank; }
    public double getStartSeconds() { return startSeconds; }
    public double getEndSeconds() { return endSeconds; }
    public double getScore() { return score; }
    public String getTitle() { return title; }
    public String getTranscript() { return transcript; }
    public String getFileName() { return fileName; }
}
