package com.portfolio.generator.service;

import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

@Service
public class JobEventService {

    public record JobEvent(
            String jobId,
            String stage,
            int progress,
            String message,
            Map<String, Object> data,
            Instant timestamp
    ) {}

    private final Map<String, List<SseEmitter>> emitters = new ConcurrentHashMap<>();
    private final Map<String, List<JobEvent>> history = new ConcurrentHashMap<>();

    public SseEmitter subscribe(String jobId) {
        SseEmitter emitter = new SseEmitter(120_000L);
        emitters.computeIfAbsent(jobId, k -> new CopyOnWriteArrayList<>()).add(emitter);

        emitter.onCompletion(() -> removeEmitter(jobId, emitter));
        emitter.onTimeout(() -> removeEmitter(jobId, emitter));
        emitter.onError(e -> removeEmitter(jobId, emitter));

        // Replay any events emitted before the client subscribed
        List<JobEvent> past = history.getOrDefault(jobId, List.of());
        for (JobEvent ev : past) {
            try {
                emitter.send(SseEmitter.event().name(ev.stage()).data(ev));
                if ("completed".equals(ev.stage()) || "failed".equals(ev.stage())) {
                    emitter.complete();
                    return emitter;
                }
            } catch (IOException e) {
                removeEmitter(jobId, emitter);
                break;
            }
        }
        return emitter;
    }

    public void emit(String jobId, String stage, int progress, String message, Map<String, Object> data) {
        JobEvent event = new JobEvent(jobId, stage, progress, message, data == null ? Map.of() : data, Instant.now());
        history.computeIfAbsent(jobId, k -> new CopyOnWriteArrayList<>()).add(event);

        List<SseEmitter> list = emitters.getOrDefault(jobId, List.of());
        for (SseEmitter emitter : list) {
            try {
                emitter.send(SseEmitter.event().name(stage).data(event));
                if ("completed".equals(stage) || "failed".equals(stage)) {
                    emitter.complete();
                }
            } catch (Exception e) {
                removeEmitter(jobId, emitter);
            }
        }
    }

    public List<JobEvent> getHistory(String jobId) {
        return history.getOrDefault(jobId, List.of());
    }

    private void removeEmitter(String jobId, SseEmitter emitter) {
        List<SseEmitter> list = emitters.get(jobId);
        if (list != null) {
            list.remove(emitter);
        }
    }
}
