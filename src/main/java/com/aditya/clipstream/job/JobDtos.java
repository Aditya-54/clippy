package com.aditya.clipstream.job;

import java.time.Instant;
import java.util.List;

public final class JobDtos {

    private JobDtos() {}

    public record JobView(Long id, String title, JobStatus status, int progress, String stageMessage, String error,
                          Double durationSeconds, int clipCount, int attempts, Instant createdAt) {
        public static JobView of(Job j) {
            return new JobView(j.getId(), j.getTitle(), j.getStatus(), j.getProgress(), j.getStageMessage(),
                    j.getError(), j.getDurationSeconds(), j.getClipCount(), j.getAttempts(), j.getCreatedAt());
        }
    }

    public record ClipView(Long id, int rank, double startSeconds, double endSeconds, double score,
                           String title, String transcript, boolean ready) {
        public static ClipView of(Clip c) {
            return new ClipView(c.getId(), c.getRank(), c.getStartSeconds(), c.getEndSeconds(),
                    Math.round(c.getScore() * 1000) / 1000.0, c.getTitle(), c.getTranscript(), c.getFileName() != null);
        }
    }

    public record JobDetail(JobView job, List<ClipView> clips) {}

    public record UploadResult(JobView job, boolean deduplicated) {}
}
