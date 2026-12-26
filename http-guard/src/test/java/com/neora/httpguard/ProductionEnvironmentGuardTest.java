package com.neora.httpguard;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.env.MockEnvironment;
import static org.assertj.core.api.Assertions.*;

class ProductionEnvironmentGuardTest {
    private static final String JWT = "qa-JWT-81yS6kmw4N7vxd3G2B9qpfzR5H0uLtCa";
    private static final String RESET = "qa-reset-7Zc5vY2gU8P1W0rAsL4eMxK9n6bD3hQf";
    private static final String INTERNAL = "qa-internal-5F9w2rJ8z4cQ6xE0kP1vD7nBs3TgLa";
    private static final String PASSWORD = "qa-password-6N4vR8kY2fW9tH5b";

    static MockEnvironment valid(String service) {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("production");
        env.withProperty("spring.application.name", service)
                .withProperty("app.jwt.secret", JWT).withProperty("app.auth.reset-secret", RESET)
                .withProperty("app.internal-api-key", INTERNAL).withProperty("spring.datasource.password", PASSWORD)
                .withProperty("spring.data.redis.password", PASSWORD)
                .withProperty("app.http.allowed-origins", "https://admin.shop.invalid,https://shop.invalid");
        return env;
    }
    private void validate(MockEnvironment env) { new ProductionEnvironmentGuard().postProcessEnvironment(env, null); }

    @ParameterizedTest @ValueSource(strings={"auth-service","gateway-service","catalog-service","cart-service","order-service","customer-service","notification-service"})
    void acceptsExplicitProductionConfigurationForEveryService(String service) { assertThatCode(() -> validate(valid(service))).doesNotThrowAnyException(); }

    @ParameterizedTest @ValueSource(strings={"production","prod","staging"})
    void noSecretsFailsEarlyForEveryStrictProfile(String profile) {
        MockEnvironment env = new MockEnvironment().withProperty("spring.application.name", "auth-service");
        env.setActiveProfiles(profile);
        assertThatThrownBy(() -> validate(env)).hasMessageContaining("app.jwt.secret");
    }

    @ParameterizedTest @ValueSource(strings={"app.jwt.secret","app.auth.reset-secret","spring.datasource.password","spring.data.redis.password"})
    void rejectsMissingSecretsWithoutPrintingOtherValues(String key) {
        MockEnvironment env = valid("auth-service").withProperty(key, "");
        assertThatThrownBy(() -> validate(env)).hasMessageContaining(key).hasMessageNotContaining(JWT).hasMessageNotContaining(PASSWORD);
    }

    @ParameterizedTest @ValueSource(strings={"change-this-development-secret-32-chars","replace-with-at-least-32-random-characters","aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa","short"," ","${MISSING_SECRET}"})
    void rejectsDefaultsPlaceholdersAndWeakInputs(String value) {
        assertThatThrownBy(() -> validate(valid("auth-service").withProperty("app.jwt.secret", value)))
                .hasMessageContaining("app.jwt.secret");
    }

    @Test void resetAndInternalKeysMustBeSeparateFromJwt() {
        assertThatThrownBy(() -> validate(valid("auth-service").withProperty("app.auth.reset-secret", JWT))).hasMessageContaining("must differ");
        assertThatThrownBy(() -> validate(valid("catalog-service").withProperty("app.internal-api-key", JWT))).hasMessageContaining("must differ");
    }

    @Test void developmentStillWorksWithoutProductionSecrets() {
        MockEnvironment env = new MockEnvironment().withProperty("spring.application.name", "auth-service");
        assertThatCode(() -> validate(env)).doesNotThrowAnyException();
        assertThat(HttpGuardPolicy.from(env).origins()).containsExactly("http://localhost:5173", "http://127.0.0.1:5173");
    }

    @Test void productionCannotMixDevDisableRateOrLoadLocalEnv() {
        MockEnvironment mixed = valid("auth-service"); mixed.setActiveProfiles("production", "dev");
        assertThatThrownBy(() -> validate(mixed)).hasMessageContaining("cannot be combined");
        assertThatThrownBy(() -> validate(valid("auth-service").withProperty("app.local-env-loaded", "true"))).hasMessageContaining(".env");
        assertThatThrownBy(() -> validate(valid("auth-service").withProperty("app.http.rate-limit.enabled", "false"))).hasMessageContaining("cannot be disabled");
        assertThatThrownBy(() -> validate(valid("auth-service").withProperty("server.forward-headers-strategy", "framework"))).hasMessageContaining("forward-headers");
    }

    @ParameterizedTest @ValueSource(strings={"*","https://*.shop.invalid","null","http://admin.shop.invalid","https://localhost","https://admin.shop.invalid/path","https://user:pass@admin.shop.invalid","https://admin.shop.invalid#fragment","https://admin.shop.invalid?query=1","https://admin.shop.invalid,",""})
    void rejectsUnsafeCorsConfiguration(String value) {
        assertThatThrownBy(() -> validate(valid("gateway-service").withProperty("app.http.allowed-origins", value))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test void productionWithoutExplicitCorsDoesNotFallBackToDev() {
        MockEnvironment env = new MockEnvironment().withProperty("spring.application.name", "gateway-service").withProperty("spring.data.redis.password", PASSWORD);
        env.setActiveProfiles("production");
        assertThatThrownBy(() -> validate(env)).hasMessageContaining("HTTPS");
    }

    @Test void validatesBodyAndRateBounds() {
        for (var entry : Map.of("max-request-bytes", "0", "max-auth-bytes", "1048577", "max-media-bytes", "33554433", "rate-limit.login-limit", "0", "rate-limit.register-window-seconds", "86401").entrySet()) {
            assertThatThrownBy(() -> validate(valid("gateway-service").withProperty("app.http." + entry.getKey(), entry.getValue()))).isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> validate(valid("gateway-service").withProperty("spring.servlet.multipart.max-request-size", "-1"))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test void stageAndProductionQuotasAreSeparateAndCannotMixProfiles() {
        MockEnvironment production=valid("gateway-service");validate(production);
        MockEnvironment staging=valid("gateway-service");staging.setActiveProfiles("staging");validate(staging);
        assertThat(HttpGuardPolicy.from(production).namespace()).endsWith(":production");
        assertThat(HttpGuardPolicy.from(staging).namespace()).endsWith(":staging");
        staging.setActiveProfiles("production","staging");
        assertThatThrownBy(()->validate(staging)).hasMessageContaining("must be separate");
    }

    @Test void serviceDatabasePasswordWorksWithoutSharedDevelopmentPassword() {
        MockEnvironment env=valid("auth-service")
                .withProperty("AUTH_DB_PASSWORD",PASSWORD)
                .withProperty("spring.datasource.password","${AUTH_DB_PASSWORD:${POSTGRES_PASSWORD}}");
        assertThatCode(()->validate(env)).doesNotThrowAnyException();
    }
}
