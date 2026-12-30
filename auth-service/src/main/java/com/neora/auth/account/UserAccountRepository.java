package com.neora.auth.account;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Repository
public class UserAccountRepository {
    private static final RowMapper<UserAccount> USER = (rs, row) -> new UserAccount(
            rs.getString("id"), rs.getString("email"), rs.getString("password_hash"),
            rs.getString("full_name"), rs.getString("phone"), rs.getString("role"),
            rs.getTimestamp("created_at").toInstant(), rs.getTimestamp("updated_at").toInstant(), rs.getLong("security_version"),
            rs.getObject("birthday", java.time.LocalDate.class),
            rs.getString("gender") == null ? null : ProfileGender.valueOf(rs.getString("gender")));
    private final JdbcTemplate jdbc;

    public UserAccountRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<UserAccount> findByEmailIgnoreCase(String email) {
        return jdbc.query("SELECT * FROM account.users WHERE LOWER(email) = LOWER(?)", USER, email)
                .stream().findFirst();
    }

    public boolean existsByEmailIgnoreCase(String email) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM account.users WHERE LOWER(email) = LOWER(?))", Boolean.class, email));
    }

    public Optional<UserAccount> findById(String id) {
        return jdbc.query("SELECT * FROM account.users WHERE id = ?", USER, id).stream().findFirst();
    }

    public Optional<UserAccount> findByEmailIgnoreCaseForUpdate(String email) {
        return jdbc.query("SELECT * FROM account.users WHERE LOWER(email)=LOWER(?) FOR UPDATE", USER, email)
                .stream().findFirst();
    }

    public Optional<UserAccount> findByIdForUpdate(String id) {
        return jdbc.query("SELECT * FROM account.users WHERE id=? FOR UPDATE", USER, id).stream().findFirst();
    }

    public UserAccount insert(UserAccount user) {
        String id = user.id() == null ? UUID.randomUUID().toString() : user.id();
        jdbc.update("""
                INSERT INTO account.users (id, email, password_hash, full_name, phone, role, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, id, user.email(), user.passwordHash(), user.fullName(), user.phone(), user.role(),
                Timestamp.from(user.createdAt()), Timestamp.from(user.updatedAt()));
        return new UserAccount(id, user.email(), user.passwordHash(), user.fullName(), user.phone(),
                user.role(), user.createdAt(), user.updatedAt());
    }

    public UserAccount save(UserAccount user) {
        if (user.id() == null) return insert(user);
        // Profile edits must not overwrite a password changed by another request.
        jdbc.update("UPDATE account.users SET full_name = ?, phone = ?, updated_at = ? WHERE id = ?",
                user.fullName(), user.phone(), Timestamp.from(user.updatedAt()), user.id());
        return findById(user.id()).orElseThrow();
    }

    public void requireEnabled(String id) {
        if (!Boolean.TRUE.equals(jdbc.queryForObject("SELECT enabled FROM account.users WHERE id=?",Boolean.class,id))) throw new org.springframework.security.authentication.BadCredentialsException("Tài khoản không hoạt động");
    }

    public UserAccount updateProfile(String id, UpdateProfileRequest request, Instant now) {
        // Change only the current account's supplied profile fields, never its credentials/role.
        jdbc.update("""
                UPDATE account.users SET full_name=?,phone=?,
                    birthday=CASE WHEN ? THEN ? ELSE birthday END,
                    gender=CASE WHEN ? THEN ? ELSE gender END,updated_at=? WHERE id=?
                """, request.getFullName().trim(),
                request.getPhone() == null || request.getPhone().isBlank() ? null : request.getPhone().trim(),
                request.birthdaySupplied(), request.getBirthday() == null ? null : java.sql.Date.valueOf(request.getBirthday()),
                request.genderSupplied(), request.getGender() == null ? null : request.getGender().name(),
                Timestamp.from(now), id);
        return findById(id).orElseThrow();
    }

    public boolean updatePassword(String id, String passwordHash, Instant now) {
        return jdbc.update("UPDATE account.users SET password_hash = ?, security_version=security_version+1, updated_at = ? WHERE id = ?",
                passwordHash, Timestamp.from(now), id) == 1;
    }
}
