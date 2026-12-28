package com.neora.gateway.filter;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.*;

class ChatbotProxyTest {
    @Test void routesChatPostToCustomerAndPreservesRateLimitResponse() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/chatbot/messages", exchange -> {
            byte[] body = exchange.getRequestBody().readAllBytes();
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.getResponseHeaders().set("Cache-Control", "no-store");
            exchange.getResponseHeaders().set("Retry-After", "30");
            exchange.sendResponseHeaders(429, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try {
            var filter = new AuthHeaderFilter("http://unused", "http://unused", "http://unused", "http://unused", "http://unused",
                    "http://127.0.0.1:" + server.getAddress().getPort());
            var request = new MockHttpServletRequest("POST", "/api/v1/chatbot/messages");
            request.setContent("{\"messages\":[]}".getBytes(StandardCharsets.UTF_8));
            request.setContentType("application/json");
            var response = new MockHttpServletResponse();
            filter.doFilter(request, response, (r, s) -> { throw new AssertionError("Unexpected route"); });
            assertThat(response.getStatus()).isEqualTo(429);
            assertThat(response.getHeader("Retry-After")).isEqualTo("30");
            assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
            assertThat(response.getContentAsString()).isEqualTo("{\"messages\":[]}");
            var rejected = new MockHttpServletResponse();
            filter.doFilter(new MockHttpServletRequest("POST", "/api/v1/chatbot-other"), rejected, (r, s) -> {});
            assertThat(rejected.getStatus()).isEqualTo(404);
        } finally { server.stop(0); }
    }
}
