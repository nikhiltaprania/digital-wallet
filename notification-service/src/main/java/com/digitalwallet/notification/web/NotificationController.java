package com.digitalwallet.notification.web;

import com.digitalwallet.notification.domain.Notification;
import com.digitalwallet.notification.repository.NotificationRepository;
import com.digitalwallet.notification.service.MockDeliveryChannel;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;

/**
 * Notification API. A user sees, streams, reads, and deletes only their own notifications
 * (scoped by the token subject); admins view any user's history and toggle the delivery fault.
 */
@RestController
@RequestMapping("/api/v1/notifications")
public class NotificationController {

    private final NotificationRepository notifications;
    private final MockDeliveryChannel channel;
    private final NotificationStream stream;

    public NotificationController(NotificationRepository notifications, MockDeliveryChannel channel,
                                  NotificationStream stream) {
        this.notifications = notifications;
        this.channel = channel;
        this.stream = stream;
    }

    /** The caller's own notifications. */
    @GetMapping
    public List<NotificationResponse> myNotifications(@AuthenticationPrincipal Jwt jwt) {
        return notifications.findByUserIdOrderByCreatedAtDesc(jwt.getSubject()).stream()
                .map(NotificationResponse::from).toList();
    }

    /** Real-time stream of new notifications for the caller (Server-Sent Events, R2). */
    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@AuthenticationPrincipal Jwt jwt) {
        return stream.subscribe(jwt.getSubject());
    }

    /** Mark one of the caller's notifications read. */
    @PatchMapping("/{id}/read")
    public ResponseEntity<Void> markRead(@AuthenticationPrincipal Jwt jwt, @PathVariable String id) {
        return notifications.findById(id)
                .filter(n -> n.getUserId().equals(jwt.getSubject()))
                .map(n -> { n.markRead(); notifications.save(n); return ResponseEntity.noContent().<Void>build(); })
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    /** Mark all of the caller's notifications read. */
    @PostMapping("/read-all")
    public ResponseEntity<Void> markAllRead(@AuthenticationPrincipal Jwt jwt) {
        List<Notification> mine = notifications.findByUserIdOrderByCreatedAtDesc(jwt.getSubject());
        for (Notification n : mine) {
            if (!n.isRead()) {
                n.markRead();
                notifications.save(n);
            }
        }
        return ResponseEntity.noContent().build();
    }

    /** Permanently delete one of the caller's notifications. */
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal Jwt jwt, @PathVariable String id) {
        return notifications.findById(id)
                .filter(n -> n.getUserId().equals(jwt.getSubject()))
                .map(n -> { notifications.deleteById(id); return ResponseEntity.noContent().<Void>build(); })
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    /** Admin view: any user's notifications (e.g. {@code userId=operations} for reconciliation alerts). */
    @GetMapping("/admin")
    public List<NotificationResponse> forUser(@RequestParam String userId) {
        return notifications.findByUserIdOrderByCreatedAtDesc(userId).stream()
                .map(NotificationResponse::from).toList();
    }

    /** Toggle the mock channel's delivery fault (drives the failed-then-retried demo). */
    @PostMapping("/admin/delivery-fault")
    public String deliveryFault(@RequestParam boolean fail) {
        channel.setForceFailure(fail);
        return "delivery forceFailure=" + channel.isForceFailure();
    }
}
