package com.neora.notification.inbox;

import java.time.Instant;

public record Notification(String id, String userId, String type, String title, String message,
                           String referenceId, boolean read, Instant createdAt) {
    public Notification markRead() {
        return new Notification(id, userId, type, title, message, referenceId, true, createdAt);
    }
}
