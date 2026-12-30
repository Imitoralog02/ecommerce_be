package com.neora.auth.account;


import java.time.Instant;
import java.time.LocalDate;

public record AuthResponse(String accessToken, String tokenType, long expiresIn,
                           String refreshToken, long refreshExpiresIn, User user) {
    public record User(String id, String email, String fullName, String phone, String role, Instant createdAt,
                       LocalDate birthday, ProfileGender gender) {
        public static User from(UserAccount account) {
            return new User(account.id(), account.email(), account.fullName(), account.phone(), account.role(), account.createdAt(),
                    account.birthday(), account.gender());
        }
    }
}
