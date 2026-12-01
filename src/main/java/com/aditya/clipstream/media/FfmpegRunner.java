package com.aditya.clipstream.media;

import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.OptionalDouble;
import java.util.concurrent.TimeUnit;
import java.util.function.DoubleConsumer;

/**
 * Runs FFmpeg/ffprobe as child processes via {@link ProcessBuilder}.
 * <ul>
 *   <li>stdout and stderr are drained on separate virtual threads; an undrained pipe fills
 *       its OS buffer and silently deadlocks the child process.</li>
 *   <li>FFmpeg is started with {@code -progress pipe:1}, so stdout carries machine-readable
 *       {@code out_time_us=...} lines that are turned into live progress callbacks.</li>
 *   <li>Every run has a hard timeout and is registered with the job's {@link CancellationToken}.</li>
 * </ul>
 */
@Component
public class FfmpegRunner {

    private static final int STDERR_TAIL_LINES = 15;

    /** Runs a command, reporting progress in seconds of media processed. */
    public void run(List<String> command, Path workDir, Duration timeout,
                    CancellationToken token, DoubleConsumer onProgressSeconds) {
        execute(command, workDir, timeout, token, line -> parseProgressSeconds(line).ifPresent(onProgressSeconds));
    }

    /** Runs a command and returns its full stdout (used for ffprobe). */
    public String capture(List<String> command, Path workDir, Duration timeout) {
        StringBuilder out = new StringBuilder();
        execute(command, workDir, timeout, new CancellationToken(), line -> out.append(line).append('\n'));
        return out.toString().trim();
    }

    private void execute(List<String> command, Path workDir, Duration timeout,
                         CancellationToken token, LineHandler stdoutHandler) {
        token.throwIfCancelled();
        Process process;
        try {
            process = new ProcessBuilder(command).directory(workDir.toFile()).start();
        } catch (IOException e) {
            throw new MediaException("Could not start " + command.getFirst() + ": " + e.getMessage()
                    + " (is FFmpeg installed and on PATH?)");
        }
        token.register(process);
        Deque<String> stderrTail = new ArrayDeque<>();
        try {
            Thread stdout = Thread.ofVirtual().start(() -> drain(process.getInputStream(), stdoutHandler));
            Thread stderr = Thread.ofVirtual().start(() -> drain(process.getErrorStream(), line -> {
                synchronized (stderrTail) {
                    if (stderrTail.size() == STDERR_TAIL_LINES) stderrTail.removeFirst();
                    stderrTail.addLast(line);
                }
            }));

            if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                process.destroyForcibly();
                throw new MediaException(command.getFirst() + " timed out after " + timeout);
            }
            stdout.join();
            stderr.join();
            token.throwIfCancelled();
            if (process.exitValue() != 0) {
                String tail;
                synchronized (stderrTail) { tail = String.join(" | ", stderrTail); }
                throw new MediaException(command.getFirst() + " exited with " + process.exitValue() + ": " + tail);
            }
        } catch (InterruptedException e) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
            throw new MediaException(command.getFirst() + " was interrupted");
        } finally {
            token.unregister(process);
        }
    }

    /** Parses FFmpeg "-progress" output: {@code out_time_us=12500000} means 12.5 s processed. */
    public static OptionalDouble parseProgressSeconds(String line) {
        if (line.startsWith("out_time_us=") || line.startsWith("out_time_ms=")) { // both are microseconds
            String value = line.substring(line.indexOf('=') + 1).trim();
            try {
                long micros = Long.parseLong(value);
                return micros >= 0 ? OptionalDouble.of(micros / 1_000_000.0) : OptionalDouble.empty();
            } catch (NumberFormatException e) {
                return OptionalDouble.empty(); // "N/A" at the very start of a run
            }
        }
        return OptionalDouble.empty();
    }

    private static void drain(InputStream stream, LineHandler handler) {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) handler.accept(line);
        } catch (IOException ignored) {
            // stream closes when the process is killed
        }
    }

    @FunctionalInterface
    private interface LineHandler {
        void accept(String line);
    }
}
