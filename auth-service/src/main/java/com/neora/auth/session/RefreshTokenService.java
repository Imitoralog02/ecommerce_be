package com.neora.auth.session;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;

@Service
public class RefreshTokenService {
    private final RefreshSessionRepository sessions;
    private final Duration ttl;
    private final SecureRandom random = new SecureRandom();

    public RefreshTokenService(RefreshSessionRepository sessions,
                               @Value("${app.auth.refresh-ttl:P30D}") Duration ttl) {
        if (ttl == null || ttl.isZero() || ttl.isNegative()) {
            throw new IllegalArgumentException("Thời hạn refresh token phải lớn hơn 0");
        }
        this.sessions = sessions;
        this.ttl = ttl;
    }

    public IssuedToken issue(String userId) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Instant now = Instant.now();
        sessions.insert(new RefreshSession(hash(token), userId, now, now.plus(ttl), null, null));
        return new IssuedToken(token, ttl.toSeconds());
    }

    @Transactional
    public RotatedToken rotate(String token) {
        String id = validHash(token);
        Instant now = Instant.now();
        String userId = sessions.consume(id, now)
                .orElseThrow(() -> new BadCredentialsException("invalid refresh token"));
        return new RotatedToken(userId, issue(userId));
    }

    public String owner(String token) {
        return sessions.owner(validHash(token), Instant.now())
                .orElseThrow(() -> new BadCredentialsException("invalid refresh token"));
    }

    public void revoke(String token) {
        String id = validHash(token);
        sessions.revoke(id, Instant.now());
    }

    public void revokeAll(String userId) {
        sessions.revokeAll(userId, Instant.now());
    }

    private String validHash(String token) {
        if (token == null || !token.matches("[A-Za-z0-9_-]{43}")) {
            throw new BadCredentialsException("invalid refresh token");
        }
        return hash(token);
    }

    private String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 không khả dụng", ex);
        }
    }

    public record IssuedToken(String value, long expiresIn) {}
    public record RotatedToken(String userId, IssuedToken token) {}
}
