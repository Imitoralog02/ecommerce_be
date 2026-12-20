package com.neora.auth.recovery;

import com.neora.auth.session.RefreshTokenService;

import com.neora.auth.account.UserAccountRepository;
import com.neora.shared.error.ConflictException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Locale;

@Service
public class PasswordResetService {
    private static final int MAX_ATTEMPTS = 5;
    private final PasswordResetChallengeRepository challenges;
    private final UserAccountRepository users;
    private final PasswordEncoder passwords;
    private final RefreshTokenService refreshTokens;
    private final JavaMailSender mail;
    private final byte[] secret;
    private final Duration ttl;
    private final Duration cooldown;
    private final String sender;
    private final SecureRandom random = new SecureRandom();

    public PasswordResetService(PasswordResetChallengeRepository challenges, UserAccountRepository users, PasswordEncoder passwords,
                                RefreshTokenService refreshTokens, JavaMailSender mail,
                                @Value("${app.auth.reset-secret}") String secret,
                                @Value("${app.auth.reset-ttl:PT10M}") Duration ttl,
                                @Value("${app.auth.reset-cooldown:PT1M}") Duration cooldown,
                                @Value("${app.auth.reset-from:noreply@neora.local}") String sender) {
        if (secret == null || secret.length() < 32 || ttl == null || ttl.isNegative() || ttl.isZero()
                || cooldown == null || cooldown.isNegative() || cooldown.isZero()) {
            throw new IllegalArgumentException("Cấu hình khôi phục mật khẩu không hợp lệ");
        }
        this.challenges = challenges;
        this.users = users;
        this.passwords = passwords;
        this.refreshTokens = refreshTokens;
        this.mail = mail;
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
        this.ttl = ttl;
        this.cooldown = cooldown;
        this.sender = sender;
    }

    public void request(String email) {
        var user = users.findByEmailIgnoreCase(normalize(email)).orElse(null);
        if (user == null) return;
        Instant now = Instant.now();
        String code = String.format(Locale.ROOT, "%08d", random.nextInt(100_000_000));
        String codeHash = hash(user.id(), code);
        if (!challenges.issue(new PasswordResetChallenge(user.id(), codeHash, now, now.plus(ttl), 0, null),
                now.minus(cooldown))) return;
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(sender);
        message.setTo(user.email());
        message.setSubject("Mã đặt lại mật khẩu NÉORA");
        message.setText("Mã đặt lại mật khẩu của bạn: " + code + "\nMã có hiệu lực "
                + ttl.toMinutes() + " phút và chỉ dùng một lần. Nếu bạn không yêu cầu, hãy bỏ qua email này.");
        try {
            mail.send(message);
        } catch (MailException failed) {
            challenges.delete(user.id(), codeHash);
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Chưa thể gửi email khôi phục");
        }
    }

    // Invalid codes must commit their attempt counter; other failures roll back the password change.
    @Transactional(noRollbackFor = IllegalArgumentException.class)
    public void confirm(String email, String code, String newPassword) {
        var user = users.findByEmailIgnoreCase(normalize(email))
                .orElseThrow(() -> new IllegalArgumentException("Mã khôi phục không hợp lệ hoặc đã hết hạn"));
        Instant now = Instant.now();
        if (!challenges.consume(user.id(), hash(user.id(), code), now, MAX_ATTEMPTS)) {
            challenges.recordFailedAttempt(user.id(), now, MAX_ATTEMPTS);
            throw new IllegalArgumentException("Mã khôi phục không hợp lệ hoặc đã hết hạn");
        }
        if (!users.updatePassword(user.id(), passwords.encode(newPassword), now)) {
            throw new ConflictException("Chưa thể đổi mật khẩu, vui lòng yêu cầu mã mới");
        }
        refreshTokens.revokeAll(user.id());
    }

    private String hash(String userId, String code) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal((userId + ":" + code)
                    .getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("HMAC-SHA256 không khả dụng", ex);
        }
    }

    private String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
