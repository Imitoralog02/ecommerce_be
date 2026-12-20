package com.neora.auth.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.annotation.Transactional;

/** Periodically removes expired sessions and password-reset challenges. */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(name = "app.auth.cleanup-enabled", havingValue = "true", matchIfMissing = true)
public class ExpiredAuthDataCleanup {
    private final JdbcTemplate jdbc;

    public ExpiredAuthDataCleanup(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Scheduled(fixedDelayString = "${app.auth.cleanup-interval-ms:3600000}")
    @Transactional
    public void deleteExpired() {
        jdbc.update("DELETE FROM session.refresh_sessions WHERE expires_at <= CURRENT_TIMESTAMP");
        jdbc.update("DELETE FROM recovery.password_reset_challenges WHERE expires_at <= CURRENT_TIMESTAMP");
    }
}
