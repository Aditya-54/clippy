package com.aditya.clipstream.job;

import com.aditya.clipstream.config.ClipStreamProperties;
import com.aditya.clipstream.highlight.Candidate;
import com.aditya.clipstream.highlight.HighlightService;
import com.aditya.clipstream.media.CancellationToken;
import com.aditya.clipstream.media.LoudnessAnalyzer;
import com.aditya.clipstream.media.MediaException;
import com.aditya.clipstream.media.MediaTools;
import com.aditya.clipstream.media.Retry;
import com.aditya.clipstream.render.CaptionWriter;
import com.aditya.clipstream.transcription.Transcript;
import com.aditya.clipstream.transcription.TranscriptionClient;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Runs a job through: extract audio -> transcribe -> find highlights -> render clips.
 *
 * <h2>Concurrency model</h2>
 * <ul>
 *   <li>Every job and every clip render runs on its own <b>virtual thread</b>.</li>
 *   <li>A <b>job semaphore</b> caps how many pipelines run at once; extra jobs wait in QUEUED.</li>
 *   <li>A separate, global <b>render semaphore</b> caps concurrent FFmpeg encoders across all jobs,
 *       because encoding is CPU-bound and unlimited parallelism would make everything slower.</li>
 *   <li>A per-job {@link CancellationToken} kills running FFmpeg processes on cancel.</li>
 * </ul>
 *
 * <h2>Fault tolerance</h2>
 * Each stage's output is saved to disk atomically and skipped if already present, so a job
 * interrupted by a crash or restart resumes from its last completed stage instead of starting over.
 */
@Component
public class JobPipeline {

    private static final Logger log = LoggerFactory.getLogger(JobPipeline.class);
    private static final double PAD_BEFORE = 0.3;
    private static final double PAD_AFTER = 0.6;

    private final JobStateService state;
    private final StorageService storage;
    private final MediaTools media;
    private final TranscriptionClient transcriber;
    private final LoudnessAnalyzer loudness;
    private final HighlightService highlights;
    private final ObjectMapper mapper;
    private final ExecutorService executor;
    private final ClipStreamProperties props;

    private final Semaphore jobSlots;
    private final Semaphore renderSlots;
    private final ConcurrentHashMap<Long, CancellationToken> running = new ConcurrentHashMap<>();

    public JobPipeline(JobStateService state, StorageService storage, MediaTools media,
                       TranscriptionClient transcriber, LoudnessAnalyzer loudness, HighlightService highlights,
                       ObjectMapper mapper, ExecutorService pipelineExecutor, ClipStreamProperties props) {
        this.state = state;
        this.storage = storage;
        this.media = media;
        this.transcriber = transcriber;
        this.loudness = loudness;
        this.highlights = highlights;
        this.mapper = mapper;
        this.executor = pipelineExecutor;
        this.props = props;
        this.jobSlots = new Semaphore(props.pipeline().maxConcurrentJobs(), true);   // fair: FIFO job order
        this.renderSlots = new Semaphore(props.pipeline().maxConcurrentRenders(), true);
    }

    /** Idempotent: submitting a job that is already running is a no-op. */
    public void submit(Long jobId) {
        CancellationToken token = new CancellationToken();
        if (running.putIfAbsent(jobId, token) != null) return;
        executor.submit(() -> run(jobId, token));
    }

    public void cancel(Long jobId) {
        CancellationToken token = running.get(jobId);
        if (token != null) token.cancel();
    }

    /** Crash recovery: jobs that were mid-flight when the app stopped are resumed on startup. */
    @EventListener(ApplicationReadyEvent.class)
    public void resumeInterruptedJobs() {
        for (Job job : state.findActive()) {
            if (job.getAttempts() >= props.pipeline().maxAttempts()) {
                state.fail(job.getId(), "Gave up after " + job.getAttempts() + " attempts");
                continue;
            }
            if (job.getStatus() != JobStatus.QUEUED) {
                state.requeue(job.getId(), "Resuming after restart");
            }
            log.info("Resuming job {}", job.getId());
            submit(job.getId());
        }
    }

    private void run(Long jobId, CancellationToken token) {
        int attemptsAtStart = -1;
        try {
            jobSlots.acquire();
            try {
                Job job = state.load(jobId);
                attemptsAtStart = job.getAttempts();
                if (job.getStatus() != JobStatus.QUEUED) return; // cancelled while waiting for a slot
                execute(job, token);
            } finally {
                jobSlots.release();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt(); // app shutting down; job resumes on next start
        } catch (Exception e) {
            if (token.isCancelled() || e instanceof CancellationException) {
                log.info("Job {} cancelled", jobId);
                state.cancel(jobId);
            } else {
                log.warn("Job {} failed: {}", jobId, e.toString());
                state.fail(jobId, describe(e));
            }
        } finally {
            running.remove(jobId, token);
            resubmitIfRetriedMeanwhile(jobId, attemptsAtStart);
        }
    }

    private void execute(Job job, CancellationToken token) throws Exception {
        Long id = job.getId();
        Path dir = storage.jobDir(id);
        Path source = dir.resolve(job.getSourceFile());
        double duration = job.getDurationSeconds() == null ? 0 : job.getDurationSeconds();

        // 1. Audio extraction
        state.advance(id, JobStatus.EXTRACTING_AUDIO, 2, "Extracting audio");
        Path wav = dir.resolve("audio.wav");
        if (!Files.exists(wav)) {
            Path partial = dir.resolve("audio.partial.wav");
            ProgressTracker tracker = new ProgressTracker(1, 2, 12);
            media.extractAudio(source, partial, token, seconds -> tracker.update(0, seconds / duration)
                    .ifPresent(p -> state.progress(id, JobStatus.EXTRACTING_AUDIO, p, "Extracting audio")));
            Files.move(partial, wav, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        }
        token.throwIfCancelled();

        // 2. Transcription (cached as transcript.json)
        state.advance(id, JobStatus.TRANSCRIBING, 15, "Transcribing speech with Whisper");
        Transcript transcript = loadOrTranscribe(dir, wav);
        if (transcript.isEmpty()) throw new PipelineException("No speech was detected in this video");
        token.throwIfCancelled();

        // 3. Highlight detection (cached as clip rows)
        state.advance(id, JobStatus.ANALYZING, 55, "Finding the best moments");
        List<Clip> clips = state.clipsOf(id);
        if (clips.isEmpty()) {
            double[] curve = loudness.perSecondDb(wav);
            List<Candidate> picks = highlights.findHighlights(transcript, curve, job.getClipCount());
            if (picks.isEmpty()) {
                throw new PipelineException("No stretch of continuous speech between %.0f and %.0f seconds was found"
                        .formatted(props.clips().minSeconds(), props.clips().maxSeconds()));
            }
            clips = state.saveClips(id, picks, PAD_BEFORE, PAD_AFTER, duration);
        }
        token.throwIfCancelled();

        // 4. Parallel rendering
        state.advance(id, JobStatus.RENDERING, 65, "Rendering clips (0/" + clips.size() + ")");
        renderAll(id, clips, transcript, source, dir, token);
        state.complete(id);
    }

    private Transcript loadOrTranscribe(Path dir, Path wav) throws Exception {
        Path file = dir.resolve("transcript.json");
        if (Files.exists(file)) return mapper.readValue(file.toFile(), Transcript.class);

        // The sidecar may be restarting or briefly overloaded: retry network / 5xx errors with backoff.
        Transcript transcript = Retry.withBackoff(3, Duration.ofSeconds(2),
                e -> e instanceof ResourceAccessException || e instanceof HttpServerErrorException,
                () -> transcriber.transcribe(wav));
        writeAtomically(file, mapper.writeValueAsBytes(transcript));
        return transcript;
    }

    private void renderAll(Long jobId, List<Clip> clips, Transcript transcript, Path source, Path dir,
                           CancellationToken token) throws Exception {
        ProgressTracker tracker = new ProgressTracker(clips.size(), 65, 34);
        AtomicInteger done = new AtomicInteger();
        List<Future<?>> futures = new ArrayList<>(clips.size());
        for (int i = 0; i < clips.size(); i++) {
            int worker = i;
            Clip clip = clips.get(i);
            futures.add(executor.submit(() -> {
                renderOne(jobId, clip, transcript, source, dir, token, fraction -> tracker.update(worker, fraction)
                        .ifPresent(p -> state.progress(jobId, JobStatus.RENDERING, p,
                                "Rendering clips (" + done.get() + "/" + clips.size() + ")")));
                done.incrementAndGet();
                return null;
            }));
        }
        try {
            for (Future<?> f : futures) f.get();
        } catch (ExecutionException e) {
            futures.forEach(f -> f.cancel(true)); // fail fast: stop sibling renders
            if (e.getCause() instanceof Exception cause) throw cause;
            throw e;
        }
    }

    private void renderOne(Long jobId, Clip clip, Transcript transcript, Path source, Path dir,
                           CancellationToken token, java.util.function.DoubleConsumer onFraction) throws Exception {
        renderSlots.acquire();
        try {
            token.throwIfCancelled();
            String out = "clip-%02d.mp4".formatted(clip.getRank());
            if (clip.getFileName() != null && Files.exists(dir.resolve(clip.getFileName()))) {
                onFraction.accept(1.0); // rendered in a previous attempt
                return;
            }
            double start = clip.getStartSeconds();
            double end = clip.getEndSeconds();
            List<Transcript.Word> words = transcript.words().stream()
                    .filter(w -> w.end() > start && w.start() < end)
                    .toList();
            String ass = "clip-%02d.ass".formatted(clip.getRank());
            Files.writeString(dir.resolve(ass), CaptionWriter.build(words, start, end, clip.getTitle()));

            String partial = "clip-%02d.partial.mp4".formatted(clip.getRank());
            media.renderVerticalClip(source, dir, start, end - start, ass, partial, token,
                    seconds -> onFraction.accept(seconds / (end - start)));
            Files.move(dir.resolve(partial), dir.resolve(out), StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);
            state.clipRendered(clip.getId(), out);
            onFraction.accept(1.0);
            log.info("Job {}: rendered {}", jobId, out);
        } finally {
            renderSlots.release();
        }
    }

    /** A retry that arrived while this run was still shutting down would otherwise be dropped. */
    private void resubmitIfRetriedMeanwhile(Long jobId, int attemptsAtStart) {
        try {
            Job job = state.load(jobId);
            if (job.getStatus() == JobStatus.QUEUED && job.getAttempts() > attemptsAtStart) submit(jobId);
        } catch (RuntimeException e) {
            log.debug("Could not check job {} after run: {}", jobId, e.getMessage());
        }
    }

    private static void writeAtomically(Path target, byte[] bytes) throws IOException {
        Path tmp = target.resolveSibling(target.getFileName() + ".partial");
        Files.write(tmp, bytes);
        Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    private static String describe(Exception e) {
        return switch (e) {
            case PipelineException p -> p.getMessage();
            case MediaException m -> "Media processing failed: " + m.getMessage();
            case ResourceAccessException r -> "Transcription service is unreachable (is the transcriber running?)";
            default -> e.getClass().getSimpleName() + ": " + e.getMessage();
        };
    }

    /** A pipeline outcome that is the input's fault, not the system's (no speech, too short...). */
    static class PipelineException extends RuntimeException {
        PipelineException(String message) {
            super(message);
        }
    }
}
