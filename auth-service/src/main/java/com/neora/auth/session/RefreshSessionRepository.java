package com.neora.auth.session;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;

@Repository
public class RefreshSessionRepository {
    private final JdbcTemplate jdbc;

    public RefreshSessionRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(RefreshSession session) {
        jdbc.update("""
                INSERT INTO session.refresh_sessions (id, user_id, created_at, expires_at)
                VALUES (?, ?, ?, ?)
                """, session.id(), session.userId(), Timestamp.from(session.createdAt()),
                Timestamp.from(session.expiresAt()));
    }

    public Optional<String> consume(String id, Instant now) {
        return jdbc.query("""
                UPDATE session.refresh_sessions SET consumed_at = ?
                WHERE id = ? AND expires_at > ? AND consumed_at IS NULL AND revoked_at IS NULL
                RETURNING user_id
                """, (rs, row) -> rs.getString("user_id"), Timestamp.from(now), id, Timestamp.from(now))
                .stream().findFirst();
    }

    public Optional<String> owner(String id, Instant now) {
        return jdbc.query("""
                SELECT user_id FROM session.refresh_sessions
                WHERE id=? AND expires_at>? AND consumed_at IS NULL AND revoked_at IS NULL
                """, (rs, row) -> rs.getString("user_id"), id, Timestamp.from(now)).stream().findFirst();
    }

    public void revoke(String id, Instant now) {
        jdbc.update("UPDATE session.refresh_sessions SET revoked_at = ? WHERE id = ? AND consumed_at IS NULL",
                Timestamp.from(now), id);
    }

    public void revokeAll(String userId, Instant now) {
        jdbc.update("UPDATE session.refresh_sessions SET revoked_at = ? WHERE user_id = ? AND revoked_at IS NULL",
                Timestamp.from(now), userId);
    }
}
