package com.callforge.notification;

import com.callforge.workspace.WorkspaceSummary;
import com.callforge.workspace.Workspaces;
import jakarta.annotation.PreDestroy;
import org.postgresql.PGConnection;
import org.postgresql.PGNotification;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.stream.Collectors;

/**
 * Live delivery. Events are published with {@code pg_notify} inside the producing transaction, so
 * they go out only if it commits, and every backend instance receives them on a dedicated
 * {@code LISTEN} connection. Each instance forwards them to the SSE streams it holds.
 */
@Component
class NotificationHub {

    static final String CHANNEL = "callforge_events";
    private static final Logger log = LoggerFactory.getLogger(NotificationHub.class);
    private static final Duration STREAM_TIMEOUT = Duration.ofMinutes(30);
    private static final int HEARTBEAT_MILLIS = 25_000;

    private record Subscriber(SseEmitter emitter, Set<UUID> workspaces) {
    }

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final Workspaces workspaces;
    private final Map<UUID, Set<Subscriber>> subscribers = new ConcurrentHashMap<>();
    private final String url;
    private final String username;
    private final String password;
    private final boolean listen;
    private volatile boolean running = true;
    private volatile Thread listener;

    NotificationHub(JdbcClient jdbc, JsonMapper json, Workspaces workspaces,
                    @Value("${spring.datasource.url}") String url,
                    @Value("${spring.datasource.username}") String username,
                    @Value("${spring.datasource.password}") String password,
                    @Value("${callforge.notifications.listen:true}") boolean listen) {
        this.jdbc = jdbc;
        this.json = json;
        this.workspaces = workspaces;
        this.url = url;
        this.username = username;
        this.password = password;
        this.listen = listen;
    }

    // ------------------------------------------------------------------ publishing (in the caller's transaction)

    void publishNotification(UUID userId, NotificationView view) {
        notify(Map.of("kind", "notification", "userId", userId, "notification", view));
    }

    void publishActivity(UUID workspaceId, String topic) {
        notify(Map.of("kind", "activity", "workspaceId", workspaceId, "topic", topic));
    }

    private void notify(Map<String, ?> payload) {
        String text = json.writeValueAsString(payload);
        if (text.length() > 7900) return; // pg_notify payload limit; the client still sees it on the next fetch
        jdbc.sql("select pg_notify(?, ?)").param(CHANNEL).param(text).query(Object.class).optional();
    }

    // ------------------------------------------------------------------ streams

    SseEmitter subscribe(UUID userId, long unread) {
        SseEmitter emitter = new SseEmitter(STREAM_TIMEOUT.toMillis());
        Set<UUID> memberOf = workspaces.forUser(userId).stream().map(WorkspaceSummary::id).collect(Collectors.toSet());
        Subscriber subscriber = new Subscriber(emitter, memberOf);
        subscribers.computeIfAbsent(userId, k -> new CopyOnWriteArraySet<>()).add(subscriber);
        Runnable remove = () -> {
            Set<Subscriber> set = subscribers.get(userId);
            if (set != null) {
                set.remove(subscriber);
                if (set.isEmpty()) subscribers.remove(userId, set);
            }
        };
        emitter.onCompletion(remove);
        emitter.onTimeout(remove);
        emitter.onError(e -> remove.run());
        send(subscriber, SseEmitter.event().name("ready").data(Map.of("unread", unread)).reconnectTime(5_000));
        return emitter;
    }

    int subscriberCount() {
        return subscribers.values().stream().mapToInt(Set::size).sum();
    }

    void dispatch(String payload) {
        JsonNode node = json.readTree(payload);
        String kind = node.path("kind").asString();
        if ("notification".equals(kind)) {
            UUID user = UUID.fromString(node.path("userId").asString());
            for (Subscriber s : subscribers.getOrDefault(user, Set.of())) {
                send(s, SseEmitter.event().name("notification").data(node.path("notification").toString()));
            }
        } else if ("activity".equals(kind)) {
            UUID workspace = UUID.fromString(node.path("workspaceId").asString());
            String data = json.writeValueAsString(Map.of("workspaceId", workspace, "topic", node.path("topic").asString()));
            subscribers.values().forEach(set -> set.forEach(s -> {
                if (s.workspaces().contains(workspace)) send(s, SseEmitter.event().name("activity").data(data));
            }));
        }
    }

    private void heartbeat() {
        subscribers.values().forEach(set -> set.forEach(s -> send(s, SseEmitter.event().comment("ping"))));
    }

    private void send(Subscriber s, SseEmitter.SseEventBuilder event) {
        try {
            s.emitter().send(event);
        } catch (IOException | IllegalStateException e) {
            s.emitter().completeWithError(e);
        }
    }

    // ------------------------------------------------------------------ LISTEN loop

    @EventListener(ApplicationReadyEvent.class)
    void start() {
        if (!listen) return;
        listener = Thread.ofVirtual().name("notification-listener").start(this::listenLoop);
    }

    @PreDestroy
    void stop() {
        running = false;
        if (listener != null) listener.interrupt();
        subscribers.values().forEach(set -> set.forEach(s -> s.emitter().complete()));
    }

    private void listenLoop() {
        while (running) {
            try (Connection connection = DriverManager.getConnection(url, username, password)) {
                try (Statement st = connection.createStatement()) {
                    st.execute("LISTEN " + CHANNEL);
                }
                PGConnection pg = connection.unwrap(PGConnection.class);
                log.info("Listening for live events on channel {}", CHANNEL);
                while (running) {
                    PGNotification[] notifications = pg.getNotifications(HEARTBEAT_MILLIS);
                    if (notifications == null || notifications.length == 0) {
                        heartbeat();
                        continue;
                    }
                    for (PGNotification n : notifications) {
                        try {
                            dispatch(n.getParameter());
                        } catch (RuntimeException e) {
                            log.warn("Could not dispatch live event", e);
                        }
                    }
                }
            } catch (Exception e) {
                if (!running) return;
                log.warn("Live event listener lost its connection; retrying in 5 s: {}", e.getMessage());
                try {
                    Thread.sleep(5_000);
                } catch (InterruptedException ie) {
                    return;
                }
            }
        }
    }
}
