package com.aditya.clipstream.job;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JobStatusTest {

    @Test
    void happyPathTransitionsAreAllowed() {
        Job job = new Job(1L, "t", "source.mp4", "abc", 120, 3, Instant.EPOCH);
        for (JobStatus next : new JobStatus[]{JobStatus.EXTRACTING_AUDIO, JobStatus.TRANSCRIBING,
                JobStatus.ANALYZING, JobStatus.RENDERING, JobStatus.COMPLETED}) {
            job.transitionTo(next, next.name(), Instant.EPOCH);
        }
        assertThat(job.getStatus()).isEqualTo(JobStatus.COMPLETED);
        assertThat(job.getProgress()).isEqualTo(100);
    }

    @Test
    void illegalTransitionsAreRejected() {
        Job job = new Job(1L, "t", "source.mp4", "abc", 120, 3, Instant.EPOCH);
        assertThatThrownBy(() -> job.transitionTo(JobStatus.RENDERING, "skip ahead", Instant.EPOCH))
                .isInstanceOf(IllegalStateException.class);

        job.transitionTo(JobStatus.CANCELLED, "x", Instant.EPOCH);
        assertThatThrownBy(() -> job.transitionTo(JobStatus.EXTRACTING_AUDIO, "x", Instant.EPOCH))
                .isInstanceOf(IllegalStateException.class);
        assertThat(JobStatus.COMPLETED.canTransitionTo(JobStatus.QUEUED)).isFalse();
    }

    @Test
    void retryCountsAttemptsAndClearsError() {
        Job job = new Job(1L, "t", "source.mp4", "abc", 120, 3, Instant.EPOCH);
        job.fail("boom", Instant.EPOCH);
        job.transitionTo(JobStatus.QUEUED, "retry", Instant.EPOCH);
        assertThat(job.getAttempts()).isEqualTo(1);
        assertThat(job.getError()).isNull();
    }

    @Test
    void progressTrackerIsMonotonicUnderConcurrentUpdates() throws InterruptedException {
        ProgressTracker tracker = new ProgressTracker(8, 65, 34);
        java.util.List<Integer> reported = java.util.Collections.synchronizedList(new java.util.ArrayList<>());

        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            IntStream.range(0, 8).forEach(worker -> pool.submit(() -> {
                for (int step = 1; step <= 100; step++) {
                    tracker.update(worker, step / 100.0).ifPresent(reported::add);
                }
            }));
            pool.shutdown();
            assertThat(pool.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }

        // Each integer percentage is reported at most once, in range, ending at base + span.
        assertThat(reported).doesNotHaveDuplicates().allMatch(p -> p > 65 && p <= 99).contains(99);
    }
}
