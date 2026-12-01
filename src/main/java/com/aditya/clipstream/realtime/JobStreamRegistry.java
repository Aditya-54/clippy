package com.aditya.clipstream.realtime;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Server-Sent Events fan-out: every browser tab watching a job gets its progress live,
 * with no polling. Multiple tabs per job are supported.
 */
@Component
public class JobStreamRegistry {

    private static final Logger log = LoggerFactory.getLogger(JobStreamRegistry.class);

    private final Map<Long, Set<SseEmitter>> emittersByJob = new ConcurrentHashMap<>();

    public SseEmitter subscribe(JobProgress current) {
        SseEmitter emitter = new SseEmitter(0L); // never times out server-side; heartbeat prunes dead clients
        Set<SseEmitter> set = emittersByJob.computeIfAbsent(current.jobId(), id -> ConcurrentHashMap.newKeySet());
        set.add(emitter);
        Runnable remove = () -> set.remove(emitter);
        emitter.onCompletion(remove);
        emitter.onTimeout(remove);
        emitter.onError(e -> remove.run());
        send(set, emitter, SseEmitter.event().name("progress").data(current));
        return emitter;
    }

    /**
     * AFTER_COMMIT so a browser never sees a state that is later rolled back.
     * fallbackExecution covers updates made outside a transaction.
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onProgress(JobProgress progress) {
        Set<SseEmitter> set = emittersByJob.get(progress.jobId());
        if (set == null) return;
        set.forEach(emitter -> send(set, emitter, SseEmitter.event().name("progress").data(progress)));
        if (progress.status().isTerminal()) {
            set.forEach(SseEmitter::complete);
            emittersByJob.remove(progress.jobId());
        }
    }

    @Scheduled(fixedRate = 20_000)
    public void heartbeat() {
        emittersByJob.values().forEach(set -> set.forEach(e -> send(set, e, SseEmitter.event().comment("ping"))));
    }

    private static void send(Set<SseEmitter> set, SseEmitter emitter, SseEmitter.SseEventBuilder event) {
        try {
            emitter.send(event);
        } catch (IOException | IllegalStateException e) {
            log.debug("Dropping dead SSE client: {}", e.getMessage());
            set.remove(emitter);
        }
    }
}
