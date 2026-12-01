package com.aditya.clippy.realtime;

import com.aditya.clippy.job.JobStatus;

/** Progress snapshot pushed to the browser over SSE. Broadcast only after the DB commit. */
public record JobProgress(Long jobId, JobStatus status, int progress, String message, String error) {}
