package com.neora.httpguard;

import java.net.URI;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.util.unit.DataSize;

public record HttpGuardPolicy(List<String> origins, ClientAddress addresses, int requestBytes,
                              int authBytes, int mediaBytes, boolean rateEnabled,
                              int loginLimit, int loginWindow, int registerLimit, int registerWindow,
                              String namespace, String service) {
    public static HttpGuardPolicy from(ConfigurableEnvironment env) {
        boolean strict = ProductionEnvironmentGuard.strict(env);
        String originValue = env.getProperty("app.http.allowed-origins", "http://localhost:5173,http://127.0.0.1:5173");
        List<String> origins = csv(originValue);
        if (origins.isEmpty()) throw new IllegalArgumentException("CORS_ALLOWED_ORIGINS must list explicit origins");
        for (String origin : origins) {
            URI uri;
            try { uri = URI.create(origin); } catch (IllegalArgumentException ex) { throw new IllegalArgumentException("Invalid CORS origin"); }
            if (uri.getHost() == null || uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null
                    || (uri.getRawPath() != null && !uri.getRawPath().isEmpty())
                    || !List.of("http", "https").contains(uri.getScheme()) || origin.contains("*") || origin.contains(" ")
                    || uri.getPort() == 0 || uri.getPort() > 65535
                    || (strict && (!uri.getScheme().equals("https") || local(uri.getHost())))) {
                throw new IllegalArgumentException("CORS origins must be exact scheme://host[:port]; staging/production require HTTPS nonlocal origins");
            }
        }
        int request = number(env, "max-request-bytes", 1048576, 32 * 1024 * 1024);
        int auth = number(env, "max-auth-bytes", 32768, request);
        int media = number(env, "max-media-bytes", 10485760, 32 * 1024 * 1024);
        // Existing native multipart limits are 8MB/file and 9MB/request.
        if (media < 9 * 1024 * 1024) throw new IllegalArgumentException("Media limit must accommodate the 9MB multipart envelope");
        long multipartRequest = DataSize.parse(env.getProperty("spring.servlet.multipart.max-request-size", "9MB")).toBytes();
        long multipartFile = DataSize.parse(env.getProperty("spring.servlet.multipart.max-file-size", "8MB")).toBytes();
        if (multipartFile < 1 || multipartRequest < multipartFile || multipartRequest > media) {
            throw new IllegalArgumentException("Native multipart limits must be positive, file <= request <= HTTP media bound");
        }
        boolean enabled = env.getProperty("app.http.rate-limit.enabled", Boolean.class, true);
        if (strict && !enabled) throw new IllegalArgumentException("Production/staging auth rate limiting cannot be disabled");
        String namespace = env.getProperty("app.http.rate-limit.namespace", "neora:http:v1");
        if (!namespace.matches("[a-zA-Z0-9:_-]{1,80}")) throw new IllegalArgumentException("Invalid rate-limit namespace");
        namespace += ":" + (Arrays.asList(env.getActiveProfiles()).contains("staging") ? "staging" : strict ? "production" : "dev");
        return new HttpGuardPolicy(origins, new ClientAddress(csv(env.getProperty("app.http.trusted-proxies", "")), strict),
                request, auth, media, enabled, rate(env, "login-limit", 10, 1000),
                rate(env, "login-window-seconds", 60, 86400), rate(env, "register-limit", 5, 1000),
                rate(env, "register-window-seconds", 600, 86400), namespace,
                ServiceIdentity.resolve(env));
    }

    public int bodyLimit(String path) {
        if (path.equals("/api/v1/chatbot/messages")) return Math.min(requestBytes, 128 * 1024);
        if (path.equals("/api/v1/auth") || path.startsWith("/api/v1/auth/")) return authBytes;
        return media(path) ? mediaBytes : requestBytes;
    }
    public boolean media(String path) {
        return path.equals("/api/v1/media") || path.startsWith("/api/v1/media/")
                || path.equals("/api/v1/admin/catalog-images") || path.startsWith("/api/v1/admin/catalog-images/");
    }
    public boolean gateway() { return service.equals("gateway-service"); }
    public boolean limitsAuthentication() { return rateEnabled && (gateway() || service.equals("auth-service")); }
    private static int number(ConfigurableEnvironment env, String key, int fallback, int maximum) {
        int value = env.getProperty("app.http." + key, Integer.class, fallback);
        if (value < 1 || value > maximum) throw new IllegalArgumentException("Invalid HTTP bound: " + key);
        return value;
    }
    private static int rate(ConfigurableEnvironment env, String key, int fallback, int maximum) {
        return number(env, "rate-limit." + key, fallback, maximum);
    }
    private static List<String> csv(String value) {
        if (value.isBlank()) return List.of();
        List<String> items = Arrays.stream(value.split(",", -1)).map(String::strip).toList();
        if (items.contains("")) throw new IllegalArgumentException("Empty allowlist entry");
        return items;
    }
    private static boolean local(String host) {
        host = host.toLowerCase(Locale.ROOT);
        return host.equals("localhost") || host.endsWith(".localhost") || host.startsWith("127.")
                || List.of("::1", "[::1]", "0.0.0.0", "10.0.2.2", "10.0.3.2").contains(host);
    }
}
