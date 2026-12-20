package com.neora.auth.recovery;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;

@Repository
public class PasswordResetChallengeRepository {
    private final JdbcTemplate jdbc;

    public PasswordResetChallengeRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public boolean issue(PasswordResetChallenge challenge, Instant issuedBefore) {
        return jdbc.update("""
                INSERT INTO recovery.password_reset_challenges (user_id, code_hash, issued_at, expires_at, attempts)
                VALUES (?, ?, ?, ?, 0)
                ON CONFLICT (user_id) DO UPDATE
                SET code_hash = EXCLUDED.code_hash, issued_at = EXCLUDED.issued_at,
                    expires_at = EXCLUDED.expires_at, attempts = 0, consumed_at = NULL
                WHERE password_reset_challenges.issued_at < ?
                """, challenge.userId(), challenge.codeHash(), Timestamp.from(challenge.issuedAt()),
                Timestamp.from(challenge.expiresAt()), Timestamp.from(issuedBefore)) == 1;
    }

    public boolean consume(String userId, String codeHash, Instant now, int maxAttempts) {
        return jdbc.update("""
                UPDATE recovery.password_reset_challenges SET consumed_at = ?
                WHERE user_id = ? AND code_hash = ? AND expires_at > ?
                    AND consumed_at IS NULL AND attempts < ?
                """, Timestamp.from(now), userId, codeHash, Timestamp.from(now), maxAttempts) == 1;
    }

    public void recordFailedAttempt(String userId, Instant now, int maxAttempts) {
        jdbc.update("""
                UPDATE recovery.password_reset_challenges SET attempts = attempts + 1
                WHERE user_id = ? AND expires_at > ? AND consumed_at IS NULL AND attempts < ?
                """, userId, Timestamp.from(now), maxAttempts);
    }

    public void delete(String userId, String codeHash) {
        jdbc.update("DELETE FROM recovery.password_reset_challenges WHERE user_id = ? AND code_hash = ?", userId, codeHash);
    }
}
