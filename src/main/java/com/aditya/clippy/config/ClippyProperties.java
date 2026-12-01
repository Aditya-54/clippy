package com.aditya.clippy.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.nio.file.Path;
import java.time.Duration;

/** Type-safe binding of the {@code clippy.*} block in application.yml. */
@ConfigurationProperties(prefix = "clippy")
public record ClippyProperties(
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
