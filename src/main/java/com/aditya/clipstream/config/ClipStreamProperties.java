package com.aditya.clipstream.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.nio.file.Path;
import java.time.Duration;

/** Type-safe binding of the {@code clipstream.*} block in application.yml. */
@ConfigurationProperties(prefix = "clipstream")
public record ClipStreamProperties(
        Path storageDir,
        String ffmpeg,
        String ffprobe,
        String transcriberUrl,
        Pipeline pipeline,
        Clips clips,
        Quota quota,
        Jwt jwt) {

    public record Pipeline(int maxConcurrentJobs, int maxConcurrentRenders, int maxAttempts, Duration stageTimeout) {}

    public record Clips(int defaultCount, double minSeconds, double maxSeconds) {}

    public record Quota(int minutesPerDay) {}

    public record Jwt(String secret, Duration ttl) {}
}
