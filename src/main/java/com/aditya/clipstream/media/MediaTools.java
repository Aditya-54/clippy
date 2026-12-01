package com.aditya.clipstream.media;

import com.aditya.clipstream.config.ClipStreamProperties;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.function.DoubleConsumer;

/** High-level FFmpeg operations used by the pipeline. */
@Component
public class MediaTools {

    private final FfmpegRunner runner;
    private final ClipStreamProperties props;

    public MediaTools(FfmpegRunner runner, ClipStreamProperties props) {
        this.runner = runner;
        this.props = props;
    }

    /** Media duration in seconds, via ffprobe. */
    public double probeDurationSeconds(Path file) {
        String out = runner.capture(List.of(props.ffprobe(), "-v", "error",
                        "-show_entries", "format=duration", "-of", "default=noprint_wrappers=1:nokey=1",
                        file.toAbsolutePath().toString()),
                file.toAbsolutePath().getParent(), Duration.ofMinutes(1));
        try {
            return Double.parseDouble(out.lines().findFirst().orElse("").trim());
        } catch (NumberFormatException e) {
            throw new MediaException("Not a readable video/audio file");
        }
    }

    /** Extracts 16 kHz mono 16-bit PCM WAV: what Whisper expects, and easy to analyse in Java. */
    public void extractAudio(Path source, Path wavOut, CancellationToken token, DoubleConsumer onProgressSeconds) {
        runner.run(List.of(props.ffmpeg(), "-y", "-nostdin", "-hide_banner", "-loglevel", "error",
                        "-progress", "pipe:1", "-nostats",
                        "-i", source.toAbsolutePath().toString(),
                        "-vn", "-ac", "1", "-ar", "16000", "-c:a", "pcm_s16le",
                        wavOut.toAbsolutePath().toString()),
                wavOut.toAbsolutePath().getParent(), props.pipeline().stageTimeout(), token, onProgressSeconds);
    }

    /**
     * Cuts [start, start+duration] and turns it into a 1080x1920 vertical clip with burned-in captions.
     * {@code -ss} before {@code -i} makes output timestamps start at 0, so the caption file can use
     * clip-relative times. The .ass file is referenced by a relative name (the process runs inside the
     * job directory) to dodge FFmpeg filter-graph path escaping, which is painful on Windows.
     */
    public void renderVerticalClip(Path source, Path workDir, double start, double duration,
                                   String assFileName, String outFileName,
                                   CancellationToken token, DoubleConsumer onProgressSeconds) {
        String filters = "scale=1080:1920:force_original_aspect_ratio=increase,crop=1080:1920,ass=" + assFileName;
        runner.run(List.of(props.ffmpeg(), "-y", "-nostdin", "-hide_banner", "-loglevel", "error",
                        "-progress", "pipe:1", "-nostats",
                        "-ss", fmt(start), "-i", source.toAbsolutePath().toString(), "-t", fmt(duration),
                        "-vf", filters,
                        "-c:v", "libx264", "-preset", "veryfast", "-crf", "23",
                        "-c:a", "aac", "-b:a", "128k", "-movflags", "+faststart",
                        outFileName),
                workDir, props.pipeline().stageTimeout(), token, onProgressSeconds);
    }

    private static String fmt(double seconds) {
        return String.format(java.util.Locale.ROOT, "%.3f", seconds);
    }
}
