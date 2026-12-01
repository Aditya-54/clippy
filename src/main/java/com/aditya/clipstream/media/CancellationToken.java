package com.aditya.clipstream.media;

import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Cooperative cancellation for one job. The pipeline checks it between stages, and every
 * external process the job starts is registered here so {@link #cancel()} can kill it
 * (and its children) immediately instead of waiting for a long FFmpeg render to finish.
 */
public final class CancellationToken {

    private volatile boolean cancelled;
    private final Set<Process> processes = ConcurrentHashMap.newKeySet();

    public void cancel() {
        cancelled = true;
        processes.forEach(CancellationToken::kill);
    }

    public boolean isCancelled() {
        return cancelled;
    }

    public void throwIfCancelled() {
        if (cancelled) throw new CancellationException("Job was cancelled");
    }

    void register(Process process) {
        processes.add(process);
        if (cancelled) kill(process); // cancel() raced with process start
    }

    void unregister(Process process) {
        processes.remove(process);
    }

    private static void kill(Process process) {
        process.descendants().forEach(ProcessHandle::destroyForcibly);
        process.destroyForcibly();
    }
}
