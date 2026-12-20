package com.neora.auth.session;

import java.time.Instant;

public record RefreshSession(
        String id,
        String userId,
        Instant createdAt,
        Instant expiresAt,
        Instant consumedAt,
        Instant revokedAt
) {}
