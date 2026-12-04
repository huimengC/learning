package com.hmdp.message;

import jakarta.annotation.PreDestroy;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** RuoYi-Vue-Plus SseEmitterManager: owned sessions, lifecycle cleanup and heartbeat. */
@Service
public class MessagePushService {
    // Flat connection IDs allow multiple tabs without old callbacks deleting a new connection.
    private final ConcurrentHashMap<String, Session> sessions = new ConcurrentHashMap<>();
    private record Session(long userId, SseEmitter emitter) {}
    public record BlogNotice(long blogId, long authorId, String title) {}

    /** Authentication is performed by the existing interceptors; no caller-supplied recipient. */
    public SseEmitter connect(long userId) {
        String id = UUID.randomUUID().toString();
        SseEmitter emitter = new SseEmitter(15 * 60 * 1000L);
        Session session = new Session(userId, emitter);
        sessions.put(id, session);
        emitter.onCompletion(() -> sessions.remove(id, session));
        emitter.onTimeout(() -> disconnect(id, session));
        emitter.onError(error -> disconnect(id, session));
        send(id, session, SseEmitter.event().comment("connected"));
        return emitter;
    }

    /** Online notification accompanies the durable Feed entry; offline history stays in Feed. */
    public void blogPublished(long userId, long blogId, long authorId, String title) {
        BlogNotice notice = new BlogNotice(blogId, authorId, title);
        sessions.forEach((id, session) -> {
            if (session.userId() == userId) {
                send(id, session, SseEmitter.event().name("blog.published").data(notice, MediaType.APPLICATION_JSON));
            }
        });
    }

    @Scheduled(fixedDelay = 25000)
    public void heartbeat() {
        sessions.forEach((id, session) -> send(id, session, SseEmitter.event().comment("heartbeat")));
    }

    private void send(String id, Session session, SseEmitter.SseEventBuilder event) {
        try {
            session.emitter().send(event);
        } catch (IOException | IllegalStateException disconnected) {
            // Client disconnects must release their session and must not fail blog publication.
            disconnect(id, session);
        }
    }

    private void disconnect(String id, Session session) {
        if (sessions.remove(id, session)) session.emitter().complete();
    }

    int connectionCount() { return sessions.size(); }

    @PreDestroy
    public void close() { sessions.forEach(this::disconnect); }
}
