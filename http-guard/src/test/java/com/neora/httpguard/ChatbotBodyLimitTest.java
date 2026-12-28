package com.neora.httpguard;

import org.junit.jupiter.api.Test;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.*;

class ChatbotBodyLimitTest {
    @Test void capsChatBodyBeforeProviderWhileRetainingOrdinaryRequestLimit() throws Exception {
        var policy = HttpGuardPolicy.from(new StandardEnvironment());
        assertThat(policy.bodyLimit("/api/v1/chatbot/messages")).isEqualTo(128 * 1024);
        assertThat(policy.bodyLimit("/api/v1/orders")).isEqualTo(1024 * 1024);
        var request = new MockHttpServletRequest("POST", "/api/v1/chatbot/messages");
        request.setContent(new byte[128 * 1024 + 1]);
        var response = new MockHttpServletResponse();
        new RequestSizeFilter(policy).doFilter(request, response, (r, s) -> { throw new AssertionError("Too large request forwarded"); });
        assertThat(response.getStatus()).isEqualTo(413);
    }
}
