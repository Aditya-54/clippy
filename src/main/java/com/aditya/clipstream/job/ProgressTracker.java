package com.aditya.clipstream.job;

import java.util.OptionalInt;

/**
 * Combines progress from N parallel workers into one overall percentage in [base, base+span].
 * Only reports when the integer percentage actually increases, which collapses thousands of
 * FFmpeg progress lines into at most ~span database writes.
 */
final class ProgressTracker {

    private final double[] parts;
    private final int base;
    private final int span;
    private int lastReported;

    ProgressTracker(int workers, int base, int span) {
        this.parts = new double[workers];
        this.base = base;
        this.span = span;
        this.lastReported = base;
    }

    synchronized OptionalInt update(int worker, double fraction) {
        if (Double.isNaN(fraction)) return OptionalInt.empty();
        parts[worker] = Math.max(parts[worker], Math.clamp(fraction, 0.0, 1.0));
        double sum = 0;
        for (double p : parts) sum += p;
        int percent = base + (int) (span * sum / parts.length);
        if (percent <= lastReported) return OptionalInt.empty();
        lastReported = percent;
        return OptionalInt.of(percent);
    }
}
