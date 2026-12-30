package com.neora.auth;

import com.neora.auth.account.AuthService;
import com.neora.auth.account.LoginRequest;
import com.neora.auth.account.RegisterRequest;
import com.neora.auth.account.UserAccountRepository;
import com.neora.shared.testing.PostgresTestDatabase;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.mail.javamail.JavaMailSender;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "management.health.mail.enabled=false", "app.http.rate-limit.enabled=false",
        "app.jwt.secret=profile-integration-secret-at-least-32-characters",
        "app.auth.reset-secret=profile-reset-integration-secret-at-least-32-characters"
})
@EnabledIfEnvironmentVariable(named = "AUTH_TEST_DB_URL", matches = ".+")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PostgresProfileIntegrationTest {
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
    @Autowired JdbcTemplate jdbc;
    @Autowired javax.sql.DataSource dataSource;
    @Autowired org.springframework.core.env.Environment environment;
    @MockitoBean JavaMailSender mail;
    private com.neora.auth.account.AuthResponse a;
    private com.neora.auth.account.AuthResponse b;
    private String email;
    private static final String DETAILS = "{\"fullName\":\"Profile A\",\"phone\":\"0901234567\","
            + "\"birthday\":\"2000-02-29\",\"gender\":\"FEMALE\"}";

    @BeforeEach
    void accounts() {
        email = UUID.randomUUID() + "@example.test";
        a = auth.register(new RegisterRequest(email, "ProfilePassword123", "Account A", null));
        b = auth.register(new RegisterRequest(UUID.randomUUID() + "@example.test", "ProfilePassword123", "Account B", null));
    }

    @AfterAll
    void cleanup() throws Exception {
        if (dataSource instanceof AutoCloseable closeable) closeable.close();
        database.close();
    }

    @Test
    void savesOnlyAuthenticatedAccountAndPreservesCredentialsAndSessions() throws Exception {
        var original = users.findById(a.user().id()).orElseThrow();
        long sessions = jdbc.queryForObject("SELECT count(*) FROM session.refresh_sessions", Long.class);
        assertThat(call("PUT", a.accessToken(), DETAILS).statusCode()).isEqualTo(200);
        var saved = users.findById(a.user().id()).orElseThrow();
        assertThat(saved.birthday()).isEqualTo(LocalDate.of(2000, 2, 29));
        assertThat(saved.gender().name()).isEqualTo("FEMALE");
        assertThat(saved.passwordHash()).isEqualTo(original.passwordHash());
        assertThat(saved.securityVersion()).isEqualTo(original.securityVersion());
        assertThat(saved.role()).isEqualTo(original.role());
        assertThat(saved.email()).isEqualTo(original.email());
        assertThat(users.findById(b.user().id()).orElseThrow().birthday()).isNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM session.refresh_sessions", Long.class)).isEqualTo(sessions);
        assertThat(call("GET", a.accessToken(), null).body()).contains("2000-02-29", "FEMALE");
    }

    @Test
    void loginAndRefreshReturnDurableServerDetailsWithoutADeviceCache() throws Exception {
        assertThat(call("PUT", a.accessToken(), DETAILS).statusCode()).isEqualTo(200);
        var login = auth.login(new LoginRequest(email, "ProfilePassword123"));
        assertThat(login.user().birthday()).isEqualTo(LocalDate.of(2000, 2, 29));
        assertThat(auth.refresh(login.refreshToken()).user().gender().name()).isEqualTo("FEMALE");
        assertThat(auth.profile(b.user().id()).birthday()).isNull();
        assertThat(auth.profile(b.user().id()).gender()).isNull();
    }

    @Test
    void omittedFieldsFromLegacyClientPreserveNewDetails() throws Exception {
        call("PUT", a.accessToken(), DETAILS);
        var result = call("PUT", a.accessToken(), "{\"fullName\":\"Legacy client\",\"phone\":null}");
        assertThat(result.statusCode()).isEqualTo(200);
        assertThat(result.body()).contains("2000-02-29", "FEMALE", "Legacy client");
    }

    @Test
    void explicitNullClearsOptionalFieldsAndIndependentFieldsCanBeOmitted() throws Exception {
        call("PUT", a.accessToken(), DETAILS);
        assertThat(call("PUT", a.accessToken(), "{\"fullName\":\"Profile A\",\"birthday\":null}").statusCode()).isEqualTo(200);
        var saved = auth.profile(a.user().id());
        assertThat(saved.birthday()).isNull();
        assertThat(saved.gender().name()).isEqualTo("FEMALE");
        assertThat(call("PUT", a.accessToken(), "{\"fullName\":\"Profile A\",\"gender\":null}").statusCode()).isEqualTo(200);
        assertThat(auth.profile(a.user().id()).gender()).isNull();
    }

    @Test
    void invalidDateGenderAndFutureBirthdayCannotPartiallyWriteProfile() throws Exception {
        call("PUT", a.accessToken(), DETAILS);
        for (String invalid : new String[]{
                "\"birthday\":\"2000-02-30\"", "\"birthday\":\"31/12/2000\"",
                "\"birthday\":\"2999-01-01\"", "\"gender\":\"INVALID\""}) {
            assertThat(call("PUT", a.accessToken(), "{\"fullName\":\"Must not save\"," + invalid + "}").statusCode()).isEqualTo(400);
            assertThat(auth.profile(a.user().id()).fullName()).isEqualTo("Profile A");
            assertThat(auth.profile(a.user().id()).birthday()).isEqualTo(LocalDate.of(2000, 2, 29));
        }
    }

    @Test
    void callerCannotSelectAnotherOwnerAndAnonymousCannotWrite() throws Exception {
        assertThat(call("PUT", "", DETAILS).statusCode()).isIn(401, 403);
        String body = DETAILS.substring(0, DETAILS.length() - 1) + ",\"id\":\"" + a.user().id() + "\",\"role\":\"ADMIN\"}";
        assertThat(call("PUT", b.accessToken(), body).statusCode()).isEqualTo(200);
        assertThat(auth.profile(a.user().id()).birthday()).isNull();
        assertThat(auth.profile(b.user().id()).birthday()).isEqualTo(LocalDate.of(2000, 2, 29));
        assertThat(auth.profile(b.user().id()).role()).isEqualTo("CUSTOMER");
    }

    @Test
    void staleLegacyProfileSaveDoesNotOverwriteNewPersonalDetailsOrPassword() throws Exception {
        var stale = users.findById(a.user().id()).orElseThrow();
        call("PUT", a.accessToken(), DETAILS);
        users.updatePassword(stale.id(), "changed-password-hash", java.time.Instant.now());
        users.save(stale.withProfile("Legacy name", "0900000000"));
        var saved = users.findById(stale.id()).orElseThrow();
        assertThat(saved.birthday()).isEqualTo(LocalDate.of(2000, 2, 29));
        assertThat(saved.gender().name()).isEqualTo("FEMALE");
        assertThat(saved.passwordHash()).isEqualTo("changed-password-hash");
        assertThat(saved.securityVersion()).isEqualTo(stale.securityVersion() + 1);
    }

    private HttpResponse<String> call(String method, String token, String body) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + environment.getProperty("local.server.port") + "/api/v1/me"))
                .header("Content-Type", "application/json");
        if (!token.isEmpty()) request.header("Authorization", "Bearer " + token);
        request.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
}
