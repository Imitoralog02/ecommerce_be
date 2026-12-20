package com.neora.auth.account;

import java.time.Instant;

public record UserAccount(
        String id,
        String email,
        String passwordHash,
        String fullName,
        String phone,
        String role,
        Instant createdAt,
        Instant updatedAt
) {
    public UserAccount withProfile(String name, String newPhone) {
        return new UserAccount(id, email, passwordHash, name, newPhone, role, createdAt, Instant.now());
    }
}
