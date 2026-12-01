package com.aditya.clipstream.job;

import com.aditya.clipstream.common.ApiException;
import com.aditya.clipstream.highlight.Candidate;
import com.aditya.clipstream.realtime.JobProgress;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * The only place job state is written. Every method is its own short transaction and
 * publishes a {@link JobProgress} event that is pushed to browsers after commit.
 */
@Service
public class JobStateService {

    private final JobRepository jobs;
    private final ClipRepository clips;
    private final ApplicationEventPublisher publisher;
    private final Clock clock;

    public JobStateService(JobRepository jobs, ClipRepository clips, ApplicationEventPublisher publisher, Clock clock) {
        this.jobs = jobs;
        this.clips = clips;
        this.publisher = publisher;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Job load(Long jobId) {
        return find(jobId);
    }

    @Transactional(readOnly = true)
    public List<Job> findActive() {
        return jobs.findByStatusIn(JobStatus.active());
    }

    @Transactional
    public void advance(Long jobId, JobStatus next, int progress, String message) {
        Job job = find(jobId);
        Instant now = clock.instant();
        job.transitionTo(next, message, now);
        job.reportProgress(progress, message, now);
        publish(job);
    }

    /**
     * Progress ticks arrive from several render threads at once. A version-checked entity
     * update would make them collide (optimistic lock failures), so this is a single atomic
     * UPDATE that only moves progress forward and only while the job is still in the given stage.
     */
    @Transactional
    public void progress(Long jobId, JobStatus stage, int percent, String message) {
        int updated = jobs.bumpProgress(jobId, stage, percent, message, clock.instant());
        if (updated == 1) {
            Job job = find(jobId);
            publish(job);
        }
    }

    @Transactional
    public void requeue(Long jobId, String message) {
        Job job = find(jobId);
        Instant now = clock.instant();
        job.transitionTo(JobStatus.QUEUED, message, now);
        job.reportProgress(0, message, now);
        publish(job);
    }

    @Transactional
    public void complete(Long jobId) {
        Job job = find(jobId);
        job.transitionTo(JobStatus.COMPLETED, "Clips ready", clock.instant());
        publish(job);
    }

    /** No-op if the job already finished (e.g. the user cancelled while it was failing). */
    @Transactional
    public void fail(Long jobId, String error) {
        Job job = find(jobId);
        if (job.getStatus().isTerminal()) return;
        job.fail(error, clock.instant());
        publish(job);
    }

    /** @return false if the job had already finished */
    @Transactional
    public boolean cancel(Long jobId) {
        Job job = find(jobId);
        if (job.getStatus().isTerminal()) return false;
        job.transitionTo(JobStatus.CANCELLED, "Cancelled", clock.instant());
        publish(job);
        return true;
    }

    @Transactional(readOnly = true)
    public List<Clip> clipsOf(Long jobId) {
        return clips.findByJobIdOrderByRankAsc(jobId);
    }

    @Transactional
    public List<Clip> saveClips(Long jobId, List<Candidate> picks, double padBefore, double padAfter, double mediaDuration) {
        clips.deleteByJobId(jobId);
        List<Clip> saved = new ArrayList<>(picks.size());
        for (int i = 0; i < picks.size(); i++) {
            Candidate c = picks.get(i);
            double start = Math.max(0, c.start() - padBefore);
            double end = Math.min(mediaDuration, c.end() + padAfter);
            saved.add(clips.save(new Clip(jobId, i + 1, start, end, c.score(), c.title(), c.text())));
        }
        return saved;
    }

    @Transactional
    public void clipRendered(Long clipId, String fileName) {
        clips.findById(clipId).ifPresent(c -> c.markRendered(fileName));
    }

    private Job find(Long jobId) {
        return jobs.findById(jobId).orElseThrow(() -> new ApiException.NotFound("Job " + jobId + " not found"));
    }

    private void publish(Job job) {
        publisher.publishEvent(new JobProgress(job.getId(), job.getStatus(), job.getProgress(),
                job.getStageMessage(), job.getError()));
    }
}
