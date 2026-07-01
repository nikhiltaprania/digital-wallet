package com.digitalwallet.notification.web;

import com.digitalwallet.notification.domain.Notification;

import java.time.Instant;

public record NotificationResponse(
        String id,
        String userId,
        String type,
        String channel,
        String title,
        String message,
        String status,
        boolean read,
        int attempts,
        String lastError,
        Instant createdAt,
        Instant sentAt
) {
    public static NotificationResponse from(Notification n) {
        return new NotificationResponse(n.getId(), n.getUserId(), n.getType().name(), n.getChannel().name(),
                n.getTitle(), n.getMessage(), n.getStatus().name(), n.isRead(), n.getAttempts(), n.getLastError(),
                n.getCreatedAt(), n.getSentAt());
    }
}
