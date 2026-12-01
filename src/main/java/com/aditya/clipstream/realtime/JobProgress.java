package com.aditya.clipstream.realtime;

import com.aditya.clipstream.job.JobStatus;

/** Progress snapshot pushed to the browser over SSE. Broadcast only after the DB commit. */
public record JobProgress(Long jobId, JobStatus status, int progress, String message, String error) {}
