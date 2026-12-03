package com.callforge.notification;

import com.callforge.shared.Page;
import com.callforge.shared.UserPrincipal;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.Map;
import java.util.UUID;

/** The signed-in user's notifications across all their workspaces. */
@Tag(name = "Notifications")
@RestController
@RequestMapping("/api/v1/notifications")
class NotificationController {

    private final Notifications notifications;
    private final NotificationHub hub;

    NotificationController(Notifications notifications, NotificationHub hub) {
        this.notifications = notifications;
        this.hub = hub;
    }

    @GetMapping
    Page<NotificationView> list(@AuthenticationPrincipal UserPrincipal user,
                                @RequestParam(defaultValue = "false") boolean unreadOnly,
                                @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return notifications.list(user.id(), unreadOnly, Math.max(0, page), Math.clamp(size, 1, 100));
    }

    @GetMapping("/unread-count")
    Map<String, Long> unreadCount(@AuthenticationPrincipal UserPrincipal user) {
        return Map.of("count", notifications.unreadCount(user.id()));
    }

    @PostMapping("/{id}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void markRead(@AuthenticationPrincipal UserPrincipal user, @PathVariable UUID id) {
        notifications.markRead(user.id(), id);
    }

    @PostMapping("/read-all")
    Map<String, Integer> markAllRead(@AuthenticationPrincipal UserPrincipal user) {
        return Map.of("updated", notifications.markAllRead(user.id()));
    }

    /**
     * Server-Sent Events: {@code ready} (with the unread count), {@code notification} (a
     * NotificationView) and {@code activity} ({@code {workspaceId, topic}}), plus a comment heartbeat.
     * Browsers reconnect automatically.
     */
    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    SseEmitter stream(@AuthenticationPrincipal UserPrincipal user, HttpServletResponse response) {
        response.setHeader("X-Accel-Buffering", "no"); // reverse proxies: do not buffer the stream
        response.setHeader("Cache-Control", "no-cache");
        return hub.subscribe(user.id(), notifications.unreadCount(user.id()));
    }
}
