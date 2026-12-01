package com.aditya.clipstream.media;

import java.time.Duration;
import java.util.concurrent.Callable;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Predicate;

/** Exponential backoff with jitter for transient failures (e.g. transcriber briefly down). */
public final class Retry {

    private Retry() {}

    public static <T> T withBackoff(int maxAttempts, Duration initialDelay,
                                    Predicate<Exception> retryable, Callable<T> action) throws Exception {
        long delayMs = initialDelay.toMillis();
        for (int attempt = 1; ; attempt++) {
            try {
                return action.call();
            } catch (Exception e) {
                if (attempt >= maxAttempts || !retryable.test(e)) throw e;
                long jitter = ThreadLocalRandom.current().nextLong(delayMs / 2 + 1);
                Thread.sleep(delayMs + jitter); // cheap on a virtual thread
                delayMs *= 2;
            }
        }
    }
}
