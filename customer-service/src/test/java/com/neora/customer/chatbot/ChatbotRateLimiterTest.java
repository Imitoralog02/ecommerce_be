package com.neora.customer.chatbot;

import com.neora.httpguard.AttemptLimiter;
import com.neora.httpguard.HttpGuardPolicy;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ChatbotRateLimiterTest {
    private final AttemptLimiter store = mock(AttemptLimiter.class);
    private final ChatbotRateLimiter limiter = new ChatbotRateLimiter(store,
            HttpGuardPolicy.from(new StandardEnvironment()), new ChatbotProperties(true, "test-key", "test-model", 12, 100));

    @Test void usesVerifiedSocketAddressAndSeparateGlobalBudget() {
        when(store.acquire(anyString(), anyInt(), anyInt())).thenReturn(new AttemptLimiter.Decision(true, 60));
        var request = new MockHttpServletRequest();
        request.setRemoteAddr("192.0.2.10");
        request.addHeader("X-Forwarded-For", "198.51.100.7");
        limiter.check(request);
        verify(store).acquire(endsWith(":chatbot:ip:192.0.2.10"), eq(12), eq(60));
        verify(store).acquire(contains(":chatbot:daily:"), eq(100), eq(86400));
        verifyNoMoreInteractions(store);
    }

    @Test void globalBudgetDenialAndRedisFailureFailClosed() {
        when(store.acquire(anyString(), anyInt(), anyInt()))
                .thenReturn(new AttemptLimiter.Decision(true, 60), new AttemptLimiter.Decision(false, 500));
        assertThatThrownBy(() -> limiter.check(new MockHttpServletRequest()))
                .isInstanceOfSatisfying(ChatbotException.class, e -> assertThat(e.status()).isEqualTo(429));
        reset(store);
        when(store.acquire(anyString(), anyInt(), anyInt())).thenThrow(new IllegalStateException("redis details"));
        assertThatThrownBy(() -> limiter.check(new MockHttpServletRequest()))
                .isInstanceOfSatisfying(ChatbotException.class, e -> {
                    assertThat(e.status()).isEqualTo(503);
                    assertThat(e.getMessage()).doesNotContain("redis details");
                });
    }
}
