package com.neora.auth.recovery;

import com.neora.auth.session.RefreshTokenService;

import com.neora.auth.account.UserAccount;
import com.neora.auth.account.UserAccountRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PasswordResetServiceTest {
    private final PasswordResetChallengeRepository challenges = mock(PasswordResetChallengeRepository.class);
    private final UserAccountRepository users = mock(UserAccountRepository.class);
    private final PasswordEncoder passwords = mock(PasswordEncoder.class);
    private final RefreshTokenService refresh = mock(RefreshTokenService.class);
    private final JavaMailSender mail = mock(JavaMailSender.class);
    private final PasswordResetService service = new PasswordResetService(challenges, users, passwords, refresh,
            mail, "a-secret-of-at-least-thirty-two-characters", Duration.ofMinutes(10),
            Duration.ofMinutes(1), "noreply@neora.local");
    private final UserAccount user = new UserAccount("user-1", "user@example.test", "old-hash", "User",
            null, "CUSTOMER", Instant.now(), Instant.now());

    @BeforeEach
    void userExists() {
        when(users.findByEmailIgnoreCase("user@example.test")).thenReturn(Optional.of(user));
    }

    @Test
    void unknownEmailGetsSameResponseWithoutSendingMail() {
        service.request("unknown@example.test");
        verifyNoInteractions(mail, challenges);
    }

    @Test
    void requestStoresOnlyHashedCodeAndSendsEightDigits() {
        when(challenges.issue(any(), any())).thenReturn(true);
        service.request(" USER@EXAMPLE.TEST ");
        var challenge = org.mockito.ArgumentCaptor.forClass(PasswordResetChallenge.class);
        var issuedBefore = org.mockito.ArgumentCaptor.forClass(Instant.class);
        verify(challenges).issue(challenge.capture(), issuedBefore.capture());
        var message = org.mockito.ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mail).send(message.capture());
        assertThat(Duration.between(issuedBefore.getValue(), challenge.getValue().issuedAt()))
                .isEqualTo(Duration.ofMinutes(1));
        String body = message.getValue().getText();
        assertThat(body).matches("(?s).*\\b[0-9]{8}\\b.*");
        String code = java.util.regex.Pattern.compile("[0-9]{8}").matcher(body).results()
                .findFirst().orElseThrow().group();
        assertThat(challenge.getValue().codeHash()).hasSize(64).doesNotContain(code);
    }

    @Test
    void validCodeChangesPasswordAndRevokesRefreshSessions() {
        when(challenges.consume(eq(user.id()), anyString(), any(Instant.class), eq(5))).thenReturn(true);
        when(passwords.encode("NewPassword123")).thenReturn("new-hash");
        when(users.updatePassword(eq(user.id()), eq("new-hash"), any(Instant.class))).thenReturn(true);

        service.confirm("user@example.test", "12345678", "NewPassword123");

        verify(users).updatePassword(eq(user.id()), eq("new-hash"), any(Instant.class));
        verify(refresh).revokeAll(user.id());
    }

    @Test
    void invalidCodeConsumesAnAttemptWithoutChangingPassword() {
        assertThatThrownBy(() -> service.confirm("user@example.test", "00000000", "NewPassword123"))
                .isInstanceOf(IllegalArgumentException.class);
        verify(challenges).recordFailedAttempt(eq(user.id()), any(Instant.class), eq(5));
        verify(passwords, never()).encode(anyString());
        verifyNoInteractions(refresh);
    }

    @Test
    void cooldownDoesNotSendAnotherEmail() {
        service.request(user.email());
        verifyNoInteractions(mail);
    }

    @Test
    void failedEmailRemovesOnlyItsChallenge() {
        when(challenges.issue(any(), any())).thenReturn(true);
        doThrow(new MailSendException("SMTP unavailable")).when(mail).send(any(SimpleMailMessage.class));

        assertThatThrownBy(() -> service.request(user.email()))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);

        var challenge = org.mockito.ArgumentCaptor.forClass(PasswordResetChallenge.class);
        verify(challenges).issue(challenge.capture(), any());
        verify(challenges).delete(user.id(), challenge.getValue().codeHash());
    }
}
