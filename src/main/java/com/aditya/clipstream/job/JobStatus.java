package com.aditya.clipstream.job;

import java.util.EnumSet;
import java.util.Set;

/**
 * Job lifecycle as an explicit state machine. Every status change goes through
 * {@link #canTransitionTo}, so illegal jumps (e.g. COMPLETED -> RENDERING) fail loudly
 * instead of corrupting state.
 *
 * <pre>
 * QUEUED -> EXTRACTING_AUDIO -> TRANSCRIBING -> ANALYZING -> RENDERING -> COMPLETED
 *    any active stage -> FAILED | CANCELLED | QUEUED (re-queued after a crash)
 *    FAILED | CANCELLED -> QUEUED (manual retry, resumes from saved artifacts)
 * </pre>
 */
public enum JobStatus {
    QUEUED, EXTRACTING_AUDIO, TRANSCRIBING, ANALYZING, RENDERING, COMPLETED, FAILED, CANCELLED;

    private static final Set<JobStatus> ACTIVE = EnumSet.of(QUEUED, EXTRACTING_AUDIO, TRANSCRIBING, ANALYZING, RENDERING);

    public boolean isTerminal() {
        return this == COMPLETED || this == FAILED || this == CANCELLED;
    }

    public boolean canTransitionTo(JobStatus next) {
        return switch (this) {
            case QUEUED -> next == EXTRACTING_AUDIO || next == FAILED || next == CANCELLED;
            case EXTRACTING_AUDIO -> next == TRANSCRIBING || isAbort(next);
            case TRANSCRIBING -> next == ANALYZING || isAbort(next);
            case ANALYZING -> next == RENDERING || isAbort(next);
            case RENDERING -> next == COMPLETED || isAbort(next);
            case FAILED, CANCELLED -> next == QUEUED;
            case COMPLETED -> false;
        };
    }

    private static boolean isAbort(JobStatus next) {
        return next == FAILED || next == CANCELLED || next == QUEUED;
    }

    public static Set<JobStatus> active() {
        return EnumSet.copyOf(ACTIVE);
    }
}
