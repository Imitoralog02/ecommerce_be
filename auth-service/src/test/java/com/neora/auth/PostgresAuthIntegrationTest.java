package com.neora.auth;

import com.neora.auth.config.ExpiredAuthDataCleanup;
import com.neora.auth.account.LoginRequest;
import com.neora.auth.account.RegisterRequest;
import com.neora.auth.account.UserAccount;
import com.neora.auth.account.UserAccountRepository;
import com.neora.auth.account.AuthService;
import com.neora.auth.account.AuthResponse;
import com.neora.auth.recovery.PasswordResetService;
import com.neora.auth.session.RefreshTokenService;
import com.neora.auth.session.RefreshSessionRepository;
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
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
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
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties = {
        "management.health.mail.enabled=false",
        "app.http.rate-limit.enabled=false",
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
    @MockitoSpyBean RefreshSessionRepository refreshSessions;
    @Autowired org.springframework.core.env.Environment environment;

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
    void passwordResetEnforcesCooldownAndSingleUseAndRevokesTokens() throws Exception {
        var previous = auth.login(new LoginRequest(user.email(), "OldPassword123"));
        String oldRefresh = previous.refreshToken();
        assertThat(profileStatus(previous.accessToken())).isEqualTo(200);
        String code = requestCode();
        resets.request(user.email());
        verify(mail, times(1)).send(any(SimpleMailMessage.class));
        resets.confirm(user.email(), code, "NewPassword123");

        var fresh = auth.login(new LoginRequest(user.email(), "NewPassword123"));
        assertThat(fresh.user().id()).isEqualTo(user.id());
        assertThat(profileStatus(previous.accessToken())).isEqualTo(401);
        assertThat(profileStatus(fresh.accessToken())).isEqualTo(200);
        assertThat(users.findById(user.id()).orElseThrow().securityVersion()).isEqualTo(user.securityVersion()+1);
        assertThatThrownBy(() -> auth.login(new LoginRequest(user.email(), "OldPassword123")))
                .isInstanceOf(BadCredentialsException.class);
        assertThatThrownBy(() -> resets.confirm(user.email(), code, "AnotherPassword123"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> tokens.rotate(oldRefresh)).isInstanceOf(BadCredentialsException.class);
    }

    @Test
    void sessionInsertFailureRollsBackRegistrationAndAllowsTheSameEmailToRetry() {
        String email=UUID.randomUUID()+"@example.test";
        var request=new RegisterRequest(email,"OldPassword123","Atomic account",null);
        doThrow(new IllegalStateException("Simulated session write failure")).when(refreshSessions).insert(any());
        try {
            assertThatThrownBy(()->auth.register(request)).isInstanceOf(IllegalStateException.class);
            assertThat(users.findByEmailIgnoreCase(email)).isEmpty();
        } finally { reset(refreshSessions); }
        var registered=auth.register(request);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM session.refresh_sessions WHERE user_id=?",Long.class,registered.user().id())).isEqualTo(1);
        assertThat(auth.login(new LoginRequest(email,"OldPassword123")).user().id()).isEqualTo(registered.user().id());
    }

    @Test
    void failedRefreshDoesNotConsumeTheOriginalSession() {
        String original=auth.login(new LoginRequest(user.email(),"OldPassword123")).refreshToken();
        doThrow(new IllegalStateException("Simulated rotation write failure")).when(refreshSessions).insert(any());
        try { assertThatThrownBy(()->auth.refresh(original)).isInstanceOf(IllegalStateException.class); }
        finally { reset(refreshSessions); }
        assertThat(auth.refresh(original).user().id()).isEqualTo(user.id());
    }

    @Test
    void failedResetRollsBackPasswordVersionAndChallenge() {
        String code=requestCode();
        doThrow(new IllegalStateException("Simulated revocation failure")).when(refreshSessions).revokeAll(eq(user.id()),any());
        try { assertThatThrownBy(()->resets.confirm(user.email(),code,"NewPassword123")).isInstanceOf(IllegalStateException.class); }
        finally { reset(refreshSessions); }
        assertThat(users.findById(user.id()).orElseThrow().securityVersion()).isEqualTo(user.securityVersion());
        assertThat(auth.login(new LoginRequest(user.email(),"OldPassword123")).user().id()).isEqualTo(user.id());
        resets.confirm(user.email(),code,"NewPassword123");
        assertThat(users.findById(user.id()).orElseThrow().securityVersion()).isEqualTo(user.securityVersion()+1);
    }

    @Test
    void concurrentLoginRefreshAndResetCannotLeaveAnOldPasswordSessionActive() throws Exception {
        var original=auth.login(new LoginRequest(user.email(),"OldPassword123"));
        String code=requestCode();
        var actions=new ArrayList<java.util.concurrent.Callable<AuthResponse>>();
        for(int i=0;i<4;i++)actions.add(()->{try{return auth.login(new LoginRequest(user.email(),"OldPassword123"));}catch(BadCredentialsException rejected){return null;}});
        actions.add(()->{try{return auth.refresh(original.refreshToken());}catch(BadCredentialsException rejected){return null;}});
        actions.add(()->{resets.confirm(user.email(),code,"NewPassword123");return null;});
        var sessions=PostgresTestDatabase.concurrently(actions);
        sessions.add(original);
        for(var session:sessions)if(session!=null){
            assertThat(profileStatus(session.accessToken())).isEqualTo(401);
            assertThatThrownBy(()->auth.refresh(session.refreshToken())).isInstanceOf(BadCredentialsException.class);
        }
        assertThat(profileStatus(auth.login(new LoginRequest(user.email(),"NewPassword123")).accessToken())).isEqualTo(200);
    }

    private int profileStatus(String token) throws Exception {
        return java.net.http.HttpClient.newHttpClient().send(java.net.http.HttpRequest.newBuilder(
                java.net.URI.create("http://127.0.0.1:"+environment.getProperty("local.server.port")+"/api/v1/me"))
                .header("Authorization","Bearer "+token).GET().build(),java.net.http.HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    @Test
    void logoutHttpRevokesRotatedRefreshWithoutRevokingOtherDeviceSessions() throws Exception {
        var tab = auth.login(new LoginRequest(user.email(), "OldPassword123"));
        var otherDevice = auth.login(new LoginRequest(user.email(), "OldPassword123"));
        var rotated = auth.refresh(tab.refreshToken());
        long version = users.findById(user.id()).orElseThrow().securityVersion();

        assertThat(authPostStatus("/auth/logout", rotated.refreshToken())).isEqualTo(204);
        assertThat(authPostStatus("/auth/logout", rotated.refreshToken())).isEqualTo(204);
        assertThat(authPostStatus("/auth/refresh", rotated.refreshToken())).isEqualTo(401);
        assertThat(authPostStatus("/auth/refresh", tab.refreshToken())).isEqualTo(401);
        assertThat(auth.refresh(otherDevice.refreshToken()).user().id()).isEqualTo(user.id());
        assertThat(users.findById(user.id()).orElseThrow().securityVersion()).isEqualTo(version);
        // Existing logout contract revokes refresh only; access JWT keeps its bounded TTL.
        assertThat(profileStatus(rotated.accessToken())).isEqualTo(200);
    }

    private int authPostStatus(String path, String refreshToken) throws Exception {
        return java.net.http.HttpClient.newHttpClient().send(java.net.http.HttpRequest.newBuilder(
                java.net.URI.create("http://127.0.0.1:"+environment.getProperty("local.server.port")+"/api/v1"+path))
                .header("Content-Type", "application/json")
                .POST(java.net.http.HttpRequest.BodyPublishers.ofString("{\"refreshToken\":\""+refreshToken+"\"}"))
                .build(), java.net.http.HttpResponse.BodyHandlers.discarding()).statusCode();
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
