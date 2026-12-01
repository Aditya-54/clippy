package com.aditya.clipstream.job;

import com.aditya.clipstream.common.ApiException;
import com.aditya.clipstream.config.ClipStreamProperties;
import com.aditya.clipstream.job.JobDtos.ClipView;
import com.aditya.clipstream.job.JobDtos.JobDetail;
import com.aditya.clipstream.job.JobDtos.JobView;
import com.aditya.clipstream.job.JobDtos.UploadResult;
import com.aditya.clipstream.media.MediaException;
import com.aditya.clipstream.media.MediaTools;
import com.aditya.clipstream.realtime.JobProgress;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Service
public class JobService {

    private static final Set<String> VIDEO_EXTENSIONS = Set.of(".mp4", ".mov", ".mkv", ".webm", ".avi", ".m4v");
    private static final int MAX_CLIPS = 10;

    private final JobRepository jobs;
    private final ClipRepository clips;
    private final JobStateService state;
    private final JobPipeline pipeline;
    private final StorageService storage;
    private final MediaTools media;
    private final ClipStreamProperties props;
    private final Clock clock;

    public JobService(JobRepository jobs, ClipRepository clips, JobStateService state, JobPipeline pipeline,
                      StorageService storage, MediaTools media, ClipStreamProperties props, Clock clock) {
        this.jobs = jobs;
        this.clips = clips;
        this.state = state;
        this.pipeline = pipeline;
        this.storage = storage;
        this.media = media;
        this.props = props;
        this.clock = clock;
    }

    /**
     * Upload flow: stream to disk + hash, dedup by SHA-256, probe duration, enforce the daily
     * quota, then create the job and hand it to the pipeline. Deliberately not one big
     * transaction: the job row must be committed before a pipeline thread can pick it up.
     */
    public UploadResult create(Long userId, MultipartFile file, Integer requestedClips, String requestedTitle) throws IOException {
        if (file == null || file.isEmpty()) throw new ApiException.BadRequest("Please choose a video file");
        String extension = extensionOf(file.getOriginalFilename());
        if (!VIDEO_EXTENSIONS.contains(extension)) {
            throw new ApiException.BadRequest("Unsupported file type. Use one of " + VIDEO_EXTENSIONS);
        }
        int clipCount = requestedClips == null ? props.clips().defaultCount() : requestedClips;
        if (clipCount < 1 || clipCount > MAX_CLIPS) {
            throw new ApiException.BadRequest("clipCount must be between 1 and " + MAX_CLIPS);
        }

        StorageService.StoredUpload upload = storage.saveIncoming(file, extension);
        try {
            var existing = jobs.findFirstByUserIdAndSha256AndStatusNotInOrderByCreatedAtDesc(
                    userId, upload.sha256(), EnumSet.of(JobStatus.FAILED, JobStatus.CANCELLED));
            if (existing.isPresent()) {
                return new UploadResult(JobView.of(existing.get()), true);
            }

            double duration;
            try {
                duration = media.probeDurationSeconds(upload.path());
            } catch (MediaException e) {
                throw new ApiException.BadRequest("This file could not be read as a video");
            }
            if (duration < props.clips().minSeconds()) {
                throw new ApiException.BadRequest("Video is too short to clip (minimum %.0f seconds)"
                        .formatted(props.clips().minSeconds()));
            }
            enforceQuota(userId, duration);

            String title = StringUtils.hasText(requestedTitle) ? requestedTitle.strip()
                    : StringUtils.stripFilenameExtension(String.valueOf(file.getOriginalFilename()));
            title = title.length() > 255 ? title.substring(0, 255) : title;

            String sourceName = "source" + extension;
            Job job = jobs.save(new Job(userId, title, sourceName, upload.sha256(), duration, clipCount, clock.instant()));
            try {
                storage.moveIntoJob(upload.path(), job.getId(), sourceName);
            } catch (IOException e) {
                jobs.delete(job);
                throw e;
            }
            pipeline.submit(job.getId());
            return new UploadResult(JobView.of(job), false);
        } finally {
            StorageService.deleteQuietly(upload.path()); // no-op once moved into the job folder
        }
    }

    public List<JobView> list(Long userId) {
        return jobs.findByUserIdOrderByCreatedAtDesc(userId).stream().map(JobView::of).toList();
    }

    public JobDetail get(Long userId, Long jobId) {
        Job job = owned(userId, jobId);
        List<ClipView> views = clips.findByJobIdOrderByRankAsc(jobId).stream().map(ClipView::of).toList();
        return new JobDetail(JobView.of(job), views);
    }

    public JobProgress currentProgress(Long userId, Long jobId) {
        Job job = owned(userId, jobId);
        return new JobProgress(job.getId(), job.getStatus(), job.getProgress(), job.getStageMessage(), job.getError());
    }

    public JobView cancel(Long userId, Long jobId) {
        owned(userId, jobId);
        pipeline.cancel(jobId); // kill FFmpeg first so the pipeline stops writing
        for (int attempt = 1; ; attempt++) {
            try {
                state.cancel(jobId);
                break;
            } catch (OptimisticLockingFailureException e) {
                if (attempt == 3) throw e; // pipeline updated the row in between; re-read and try again
            }
        }
        return JobView.of(state.load(jobId));
    }

    /** Re-runs a failed or cancelled job; completed stages are reused, not redone. */
    public JobView retry(Long userId, Long jobId) {
        Job job = owned(userId, jobId);
        if (job.getStatus() != JobStatus.FAILED && job.getStatus() != JobStatus.CANCELLED) {
            throw new ApiException.Conflict("Only failed or cancelled jobs can be retried");
        }
        state.requeue(jobId, "Retrying");
        pipeline.submit(jobId);
        return JobView.of(state.load(jobId));
    }

    public void delete(Long userId, Long jobId) {
        Job job = owned(userId, jobId);
        if (!job.getStatus().isTerminal()) {
            throw new ApiException.Conflict("Cancel the job before deleting it");
        }
        storage.deleteJobDir(jobId);
        jobs.delete(job); // clips cascade in the database
    }

    public Path clipFile(Long userId, Long jobId, Long clipId) {
        owned(userId, jobId);
        Clip clip = clips.findByIdAndJobId(clipId, jobId)
                .orElseThrow(() -> new ApiException.NotFound("Clip not found"));
        if (clip.getFileName() == null) throw new ApiException.Conflict("This clip is still rendering");
        return storage.fileInJob(jobId, clip.getFileName());
    }

    /** Someone else's job looks exactly like a missing job: no information leak. */
    private Job owned(Long userId, Long jobId) {
        return jobs.findByIdAndUserId(jobId, userId)
                .orElseThrow(() -> new ApiException.NotFound("Job " + jobId + " not found"));
    }

    private void enforceQuota(Long userId, double durationSeconds) {
        var startOfDay = LocalDate.now(clock).atStartOfDay().toInstant(ZoneOffset.UTC);
        double usedMinutes = jobs.sumDurationSince(userId, startOfDay) / 60.0;
        int limit = props.quota().minutesPerDay();
        if (usedMinutes + durationSeconds / 60.0 > limit) {
            throw new ApiException.QuotaExceeded("Daily limit of %d minutes reached (%.0f used today)"
                    .formatted(limit, usedMinutes));
        }
    }

    private static String extensionOf(String filename) {
        String ext = StringUtils.getFilenameExtension(filename);
        return ext == null ? "" : "." + ext.toLowerCase(Locale.ROOT);
    }
}
