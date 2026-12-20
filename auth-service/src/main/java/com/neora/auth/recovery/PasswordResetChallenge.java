package com.neora.auth.recovery;

import java.time.Instant;

public record PasswordResetChallenge(String userId, String codeHash, Instant issuedAt,
                                     Instant expiresAt,
                                     int attempts, Instant consumedAt) {}
