package com.neora.auth;

import com.neora.auth.config.ExpiredAuthDataCleanup;
import com.neora.auth.account.LoginRequest;
import com.neora.auth.account.RegisterRequest;
import com.neora.auth.account.UserAccount;
import com.neora.auth.account.UserAccountRepository;
import com.neora.auth.account.AuthService;
import com.neora.auth.recovery.PasswordResetService;
import com.neora.auth.session.RefreshTokenService;
import com.neora.shared.error.ConflictException;
import com.neora.shared.testing.PostgresTestDatabase;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Runs the full module-schema migrations in an isolated disposable database. */
@SpringBootTest(properties = {
        "management.health.mail.enabled=false",
        "app.jwt.secret=postgres-auth-integration-secret-at-least-32-characters",
        "app.auth.reset-secret=postgres-reset-integration-secret-at-least-32-characters"
})
@EnabledIfEnvironmentVariable(named = "AUTH_TEST_DB_URL", matches = ".+")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PostgresAuthIntegrationTest {
    private static PostgresTestDatabase database;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        if (database == null) database = new PostgresTestDatabase("auth", System.getenv("AUTH_TEST_DB_URL"),
                System.getenv("AUTH_TEST_DB_USERNAME"), System.getenv("AUTH_TEST_DB_PASSWORD"));
        properties.add("spring.datasource.url", database::url);
        properties.add("spring.datasource.username", () -> System.getenv("AUTH_TEST_DB_USERNAME"));
        properties.add("spring.datasource.password", () -> System.getenv("AUTH_TEST_DB_PASSWORD"));
        properties.add("spring.flyway.default-schema", () -> "public");
        properties.add("spring.flyway.schemas", () -> "public");
    }

    @Autowired AuthService auth;
    @Autowired UserAccountRepository users;
    @Autowired RefreshTokenService tokens;
    @Autowired PasswordResetService resets;
    @Autowired ExpiredAuthDataCleanup cleanup;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;
    @Autowired javax.sql.DataSource dataSource;
    @MockitoBean JavaMailSender mail;

    private UserAccount user;

    @BeforeEach
    void createUser() {
        reset(mail);
        var response = auth.register(new RegisterRequest(UUID.randomUUID() + "@example.test",
                "OldPassword123", "Test User", null));
        user = users.findById(response.user().id()).orElseThrow();
    }

    @AfterAll
    void removeTestDatabase() throws Exception {
        if (dataSource instanceof AutoCloseable closeable) closeable.close();
        database.close();
    }

    @Test
    void registrationLoginAndProfileUsePostgres() {
        assertThat(auth.login(new LoginRequest(user.email().toUpperCase(), "OldPassword123")).user().id())
                .isEqualTo(user.id());
        assertThatThrownBy(() -> auth.register(new RegisterRequest(user.email().toUpperCase(),
                "OldPassword123", "Duplicate", null))).isInstanceOf(ConflictException.class);
        // Simulate a profile loaded before a concurrent password change.
        users.updatePassword(user.id(), "new-password-hash", java.time.Instant.now());
        users.save(user.withProfile("Updated", "0123456789"));
        var saved = users.findById(user.id()).orElseThrow();
        assertThat(saved.fullName()).isEqualTo("Updated");
        assertThat(saved.passwordHash()).isEqualTo("new-password-hash");
    }

    @Test
    void databaseEnforcesCaseInsensitiveEmailUniqueness() {
        assertThatThrownBy(() -> users.insert(new UserAccount(null, user.email().toUpperCase(), "hash",
                "Duplicate", null, "CUSTOMER", user.createdAt(), user.updatedAt())))
                .isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
    }

    @Test
    void concurrentRefreshConsumesTokenExactlyOnce() throws Exception {
        String original = tokens.issue(user.id()).value();
        var start = new CountDownLatch(1);
        var results = new ArrayList<Future<Boolean>>();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < 8; i++) {
                results.add(executor.submit(() -> {
                    start.await();
                    try {
                        tokens.rotate(original);
                        return true;
                    } catch (BadCredentialsException expected) {
                        return false;
                    }
                }));
            }
            start.countDown();
            int successes = 0;
            for (var result : results) if (result.get()) successes++;
            assertThat(successes).isEqualTo(1);
        }
    }

    @Test
    void expiredAndRevokedTokensCannotRotate() {
        String expired = tokens.issue(user.id()).value();
        jdbc.update("UPDATE session.refresh_sessions SET created_at=CURRENT_TIMESTAMP-INTERVAL '31 days',expires_at = CURRENT_TIMESTAMP - INTERVAL '1 second' WHERE user_id = ?",
                user.id());
        assertThatThrownBy(() -> tokens.rotate(expired)).isInstanceOf(BadCredentialsException.class);
        String revoked = tokens.issue(user.id()).value();
        tokens.revoke(revoked);
        assertThatThrownBy(() -> tokens.rotate(revoked)).isInstanceOf(BadCredentialsException.class);
    }

    @Test
    void rolledBackRotationLeavesOriginalTokenUsable() {
        String original = tokens.issue(user.id()).value();
        assertThatThrownBy(() -> new TransactionTemplate(transactions).executeWithoutResult(status -> {
            tokens.rotate(original);
            throw new IllegalStateException("Simulated failure");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(tokens.rotate(original).userId()).isEqualTo(user.id());
    }

    @Test
    void passwordResetEnforcesCooldownAndSingleUseAndRevokesTokens() {
        String oldRefresh = tokens.issue(user.id()).value();
        String code = requestCode();
        resets.request(user.email());
        verify(mail, times(1)).send(any(SimpleMailMessage.class));
        resets.confirm(user.email(), code, "NewPassword123");

        assertThat(auth.login(new LoginRequest(user.email(), "NewPassword123")).user().id()).isEqualTo(user.id());
        assertThatThrownBy(() -> auth.login(new LoginRequest(user.email(), "OldPassword123")))
                .isInstanceOf(BadCredentialsException.class);
        assertThatThrownBy(() -> resets.confirm(user.email(), code, "AnotherPassword123"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> tokens.rotate(oldRefresh)).isInstanceOf(BadCredentialsException.class);
    }

    @Test
    void fiveWrongCodesPersistAttemptsAndBlockCorrectCode() {
        String code = requestCode();
        String wrongCode = code.equals("00000000") ? "11111111" : "00000000";
        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> resets.confirm(user.email(), wrongCode, "NewPassword123"))
                    .isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(jdbc.queryForObject("SELECT attempts FROM recovery.password_reset_challenges WHERE user_id = ?",
                Integer.class, user.id())).isEqualTo(5);
        assertThatThrownBy(() -> resets.confirm(user.email(), code, "NewPassword123"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(auth.login(new LoginRequest(user.email(), "OldPassword123")).user().id()).isEqualTo(user.id());
    }

    @Test
    void expiredChallengeIsRejectedAndCleanupRemovesExpiredRows() {
        String code = requestCode();
        jdbc.update("UPDATE recovery.password_reset_challenges SET issued_at=CURRENT_TIMESTAMP-INTERVAL '11 minutes',expires_at = CURRENT_TIMESTAMP - INTERVAL '1 second' WHERE user_id = ?",
                user.id());
        jdbc.update("UPDATE session.refresh_sessions SET created_at=CURRENT_TIMESTAMP-INTERVAL '31 days',expires_at = CURRENT_TIMESTAMP - INTERVAL '1 second' WHERE user_id = ?",
                user.id());
        assertThatThrownBy(() -> resets.confirm(user.email(), code, "NewPassword123"))
                .isInstanceOf(IllegalArgumentException.class);
        cleanup.deleteExpired();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM recovery.password_reset_challenges WHERE user_id = ?",
                Integer.class, user.id())).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM session.refresh_sessions WHERE user_id = ?",
                Integer.class, user.id())).isZero();
    }

    private String requestCode() {
        resets.request(user.email());
        var message = org.mockito.ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mail).send(message.capture());
        return java.util.regex.Pattern.compile("[0-9]{8}").matcher(message.getValue().getText())
                .results().findFirst().orElseThrow().group();
    }
}
