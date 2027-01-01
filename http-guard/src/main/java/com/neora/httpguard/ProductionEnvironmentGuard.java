package com.neora.httpguard;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

/** Runs after config data, before datasource/Flyway or any HTTP listener starts. */
public final class ProductionEnvironmentGuard implements EnvironmentPostProcessor, Ordered {
    @Override public int getOrder() { return Ordered.LOWEST_PRECEDENCE; }

    public static boolean strict(ConfigurableEnvironment env) {
        return Arrays.stream(env.getActiveProfiles()).anyMatch(Set.of("production", "prod", "staging")::contains);
    }

    @Override public void postProcessEnvironment(ConfigurableEnvironment env, SpringApplication application) {
        Map<String, Object> defaults = new LinkedHashMap<>();
        defaults.put("app.http.allowed-origins", "${CORS_ALLOWED_ORIGINS:http://localhost:5173,http://127.0.0.1:5173}");
        defaults.put("app.http.trusted-proxies", "${HTTP_TRUSTED_PROXIES:}");
        defaults.put("app.http.max-request-bytes", "${HTTP_MAX_REQUEST_BYTES:1048576}");
        defaults.put("app.http.max-auth-bytes", "${HTTP_MAX_AUTH_BYTES:32768}");
        defaults.put("app.http.max-media-bytes", "${HTTP_MAX_MEDIA_BYTES:10485760}");
        defaults.put("app.http.rate-limit.enabled", "${AUTH_RATE_LIMIT_ENABLED:true}");
        defaults.put("app.http.rate-limit.login-limit", "${AUTH_RATE_LOGIN_LIMIT:10}");
        defaults.put("app.http.rate-limit.login-window-seconds", "${AUTH_RATE_LOGIN_WINDOW_SECONDS:60}");
        defaults.put("app.http.rate-limit.register-limit", "${AUTH_RATE_REGISTER_LIMIT:5}");
        defaults.put("app.http.rate-limit.register-window-seconds", "${AUTH_RATE_REGISTER_WINDOW_SECONDS:600}");
        defaults.put("app.http.rate-limit.namespace", "${AUTH_RATE_NAMESPACE:neora:http:v1}");
        defaults.put("spring.data.redis.host", "${REDIS_HOST:localhost}");
        defaults.put("spring.data.redis.port", "${REDIS_PORT:6379}");
        defaults.put("spring.data.redis.username", "${REDIS_USERNAME:}");
        defaults.put("spring.data.redis.password", "${REDIS_PASSWORD:}");
        defaults.put("spring.data.redis.ssl.enabled", "${REDIS_SSL_ENABLED:false}");
        defaults.put("spring.data.redis.connect-timeout", "2s");
        defaults.put("spring.data.redis.timeout", "2s");
        defaults.put("server.forward-headers-strategy", "none");
        defaults.put("server.max-http-request-header-size", "16KB");
        defaults.put("server.tomcat.connection-timeout", "10s");
        defaults.put("server.tomcat.max-swallow-size", "2MB");
        defaults.put("server.tomcat.max-http-form-post-size", "1MB");
        defaults.put("server.error.include-message", "never");
        defaults.put("server.error.include-stacktrace", "never");
        // Multipart parsers use the native servlet stream, independently of wrappers.
        defaults.put("spring.servlet.multipart.max-file-size", "8MB");
        defaults.put("spring.servlet.multipart.max-request-size", "9MB");
        env.getPropertySources().addLast(new MapPropertySource("httpGuardDefaults", defaults));
        if (!strict(env)) return;
        if (Arrays.stream(env.getActiveProfiles()).anyMatch(Set.of("dev", "development", "test", "local")::contains)) {
            throw new IllegalStateException("Production/staging cannot be combined with dev/test/local profiles");
        }
        List<String> profiles = Arrays.asList(env.getActiveProfiles());
        if (profiles.contains("staging") && (profiles.contains("production") || profiles.contains("prod"))) {
            fail("Staging and production profiles must be separate");
        }
        if (env.getProperty("app.local-env-loaded", Boolean.class, false)) {
            throw new IllegalStateException("Production/staging must not load the development .env through bootRun");
        }
        String service = ServiceIdentity.resolve(env);
        if (!service.equals("gateway-service")) secret(env, "app.jwt.secret", 32);
        if (Set.of("catalog-service", "cart-service", "order-service", "inventory-service", "payment-service").contains(service)) {
            String internal = secret(env, "app.internal-api-key", 32);
            if (internal.equals(env.getProperty("app.jwt.secret"))) fail("app.internal-api-key must differ from JWT secret");
        }
        if (service.equals("auth-service")) {
            String reset = secret(env, "app.auth.reset-secret", 32);
            if (reset.equals(env.getProperty("app.jwt.secret"))) fail("PASSWORD_RESET_SECRET must differ from JWT secret");
        }
        if (!Set.of("gateway-service", "cart-service").contains(service)) secret(env, "spring.datasource.password", 16);
        secret(env, "spring.data.redis.password", 16);
        if (!"none".equalsIgnoreCase(env.getProperty("server.forward-headers-strategy"))) {
            fail("Use server.forward-headers-strategy=none and explicit HTTP_TRUSTED_PROXIES");
        }
        // Validate CORS, bounds and rate policy even before auto-configuration.
        HttpGuardPolicy.from(env);
    }

    private static String secret(ConfigurableEnvironment env, String property, int minimum) {
        String value;
        try { value = env.getProperty(property, ""); }
        catch (IllegalArgumentException ex) { value = ""; }
        String lower = value.toLowerCase(Locale.ROOT);
        if (value.length() < minimum || !value.equals(value.strip()) || value.chars().anyMatch(Character::isWhitespace)
                || value.chars().anyMatch(Character::isISOControl) || value.chars().distinct().count() < 8
                || List.of("change-this", "replace-with", "changeme", "example", "development", "<", ">").stream().anyMatch(lower::contains)) {
            fail(property + " requires an explicit non-placeholder secret (minimum " + minimum + " characters)");
        }
        return value;
    }

    private static void fail(String message) { throw new IllegalStateException(message); }
}
