package com.digitalwallet.notification.web;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Server-Sent Events fan-out (R2, docs/16 §A2). Holds the open SSE connections per user and
 * pushes a {@code notification} event the moment one is generated — so the UI updates without
 * polling or a page refresh. SSE is the right fit here: server→client only, plain HTTP (streams
 * through the reactive gateway), with the browser sending a normal Bearer token (the SPA reads
 * the stream via fetch, so no token-in-URL workaround is needed).
 */
@Component
public class NotificationStream {

    private static final Logger log = LoggerFactory.getLogger(NotificationStream.class);
    private static final long TIMEOUT_MS = 30 * 60 * 1000L; // 30 minutes; the client reconnects

    private final Map<String, Set<SseEmitter>> byUser = new ConcurrentHashMap<>();

    /** Open a stream for a user; auto-cleans on completion/timeout/error. */
    public SseEmitter subscribe(String userId) {
        SseEmitter emitter = new SseEmitter(TIMEOUT_MS);
        byUser.computeIfAbsent(userId, k -> ConcurrentHashMap.newKeySet()).add(emitter);
        emitter.onCompletion(() -> remove(userId, emitter));
        emitter.onTimeout(() -> remove(userId, emitter));
        emitter.onError(e -> remove(userId, emitter));
        try {
            emitter.send(SseEmitter.event().name("connected").data("ok"));
        } catch (IOException e) {
            remove(userId, emitter);
        }
        return emitter;
    }

    /** Push a freshly-generated notification to all of that user's open streams. */
    public void publish(String userId, Object notification) {
        Set<SseEmitter> set = byUser.get(userId);
        if (set == null) {
            return;
        }
        for (SseEmitter emitter : set) {
            try {
                emitter.send(SseEmitter.event().name("notification").data(notification));
            } catch (Exception e) {
                remove(userId, emitter);
            }
        }
    }

    /** Keep-alive comments so idle connections aren't dropped by proxies/timeouts. */
    @Scheduled(fixedDelay = 25000)
    public void heartbeat() {
        byUser.forEach((userId, set) -> set.forEach(emitter -> {
            try {
                emitter.send(SseEmitter.event().comment("ping"));
            } catch (Exception e) {
                remove(userId, emitter);
            }
        }));
    }

    private void remove(String userId, SseEmitter emitter) {
        Set<SseEmitter> set = byUser.get(userId);
        if (set != null) {
            set.remove(emitter);
            if (set.isEmpty()) {
                byUser.remove(userId);
            }
        }
    }
}
