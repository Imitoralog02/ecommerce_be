package com.neora.notification.inbox;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;

@Repository
public class NotificationRepository {
    private final JdbcTemplate jdbc;
    private static final RowMapper<Notification> NOTIFICATION = (rs, row) -> new Notification(
            rs.getString("id"), rs.getString("user_id"), rs.getString("type"), rs.getString("title"),
            rs.getString("message"), rs.getString("reference_id"), rs.getBoolean("is_read"),
            rs.getTimestamp("created_at").toInstant());

    public NotificationRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public Notification insert(Notification notification) {
        jdbc.update("""
                INSERT INTO inbox.notifications (id, user_id, type, title, message, reference_id, is_read, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, notification.id(), notification.userId(), notification.type(), notification.title(),
                notification.message(), notification.referenceId(), notification.read(), Timestamp.from(notification.createdAt()));
        return notification;
    }

    public List<Notification> findByUserIdOrderByCreatedAtDesc(String userId) {
        return jdbc.query("SELECT * FROM inbox.notifications WHERE user_id = ? ORDER BY created_at DESC, id", NOTIFICATION, userId);
    }

    public Optional<Notification> markRead(String id, String userId) {
        return jdbc.query("UPDATE inbox.notifications SET is_read = TRUE WHERE id = ? AND user_id = ? RETURNING *",
                NOTIFICATION, id, userId).stream().findFirst();
    }
}
