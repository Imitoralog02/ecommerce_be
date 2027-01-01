package com.neora.auth.session;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.BadCredentialsException;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.HexFormat;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import org.mockito.ArgumentCaptor;

class RefreshTokenServiceTest {
    private RefreshSessionRepository sessions;
    private RefreshTokenService tokens;

    @BeforeEach
    void setUp() {
        sessions = mock(RefreshSessionRepository.class);
        tokens = new RefreshTokenService(sessions, Duration.ofDays(30));
    }

    @Test
    void issuePersistsOnlyHashAndExpiry() throws Exception {
        RefreshTokenService.IssuedToken issued = tokens.issue("user-1");
        ArgumentCaptor<RefreshSession> session = ArgumentCaptor.forClass(RefreshSession.class);
        verify(sessions).insert(session.capture());

        assertEquals(43, issued.value().length());
        assertEquals(Duration.ofDays(30).toSeconds(), issued.expiresIn());
        assertEquals("user-1", session.getValue().userId());
        assertNotEquals(issued.value(), session.getValue().id());
        assertEquals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(issued.value().getBytes(StandardCharsets.US_ASCII))), session.getValue().id());
        assertEquals(Duration.ofDays(30), Duration.between(session.getValue().createdAt(), session.getValue().expiresAt()));
    }

    @Test
    void rotationConsumesOnceAndCreatesNewToken() {
        RefreshTokenService.IssuedToken original = tokens.issue("user-1");
        when(sessions.consume(anyString(), any(Instant.class)))
                .thenReturn(Optional.of("user-1"))
                .thenReturn(Optional.empty());

        RefreshTokenService.RotatedToken rotated = tokens.rotate(original.value());
        assertEquals("user-1", rotated.userId());
        assertNotEquals(original.value(), rotated.token().value());
        assertThrows(BadCredentialsException.class, () -> tokens.rotate(original.value()));
        verify(sessions, times(2)).insert(any(RefreshSession.class));
    }

    @Test
    void malformedTokenIsRejectedWithoutDatabaseLookup() {
        assertThrows(BadCredentialsException.class, () -> tokens.rotate("bad"));
        assertThrows(BadCredentialsException.class, () -> tokens.revoke(null));
        verifyNoInteractions(sessions);
    }

    @Test
    void logoutRevokesRefreshToken() {
        String token = tokens.issue("user-1").value();
        tokens.revoke(token);
        verify(sessions).revoke(anyString(), any(Instant.class));
    }
}
