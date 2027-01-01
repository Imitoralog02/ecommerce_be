package com.neora.customer.chatbot;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.*;

class GeminiChatClientTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private HttpServer server;
    private final AtomicInteger calls = new AtomicInteger();
    private final AtomicReference<String> body = new AtomicReference<>();
    private final AtomicReference<String> key = new AtomicReference<>();
    private final AtomicReference<String> query = new AtomicReference<>();
    private String response;
    private int status;

    @BeforeEach void start() throws Exception {
        status = 200;
        response = completion("{\"answer\":\"Bạn nhận 100 xu mỗi ngày, tương đương 100đ demo.\",\"actions\":[\"COINS\",\"DANGEROUS\",\"COINS\"]}");
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            calls.incrementAndGet();
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            key.set(exchange.getRequestHeaders().getFirst("x-goog-api-key"));
            query.set(exchange.getRequestURI().getRawQuery());
            byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
    }

    @AfterEach void stop() { server.stop(0); }

    private GeminiChatClient client(boolean enabled, String credential) {
        return new GeminiChatClient(new ChatbotProperties(enabled, credential, "test-model", 12, 100),
                mapper, HttpClient.newHttpClient(), URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/generate"));
    }
    private List<ChatbotRequest.Turn> turns() { return List.of(new ChatbotRequest.Turn("user", "Điểm danh được bao nhiêu xu?")); }
    private String completion(String text) {
        return mapper.writeValueAsString(Map.of("candidates", List.of(Map.of(
                "finishReason", "STOP", "content", Map.of("parts", List.of(
                        Map.of("thought", true, "text", "internal provider reasoning"), Map.of("text", text)))))));
    }

    @Test void sendsCredentialsOnlyInHeaderAndEnforcesStructuredReply() {
        var reply = client(true, "test-key-not-real").generate("NEORA trusted instructions", turns());
        assertThat(reply.answer()).contains("100 xu");
        assertThat(reply.answer()).doesNotContain("internal provider reasoning");
        assertThat(reply.actions()).containsExactly("COINS");
        assertThat(key.get()).isEqualTo("test-key-not-real");
        assertThat(query.get()).isNull();
        var sent = mapper.readTree(body.get());
        assertThat(sent.path("systemInstruction").path("parts").get(0).path("text").asString()).isEqualTo("NEORA trusted instructions");
        assertThat(sent.path("contents").get(0).path("role").asString()).isEqualTo("user");
        assertThat(sent.path("generationConfig").path("maxOutputTokens").asInt()).isEqualTo(2048);
        assertThat(body.get()).doesNotContain("test-key-not-real");
    }

    @Test void mapsAssistantHistoryToModelWithoutAcceptingClientSystemInstructions() {
        var history = List.of(new ChatbotRequest.Turn("user", "Ví là gì?"),
                new ChatbotRequest.Turn("assistant", "Ví demo."), new ChatbotRequest.Turn("user", "Kích hoạt ra sao?"));
        client(true, "test-key").generate("trusted", history);
        assertThat(mapper.readTree(body.get()).path("contents").get(1).path("role").asString()).isEqualTo("model");
    }

    @Test void missingOrDisabledCredentialNeverCallsProviderOrLeaksThroughProperties() {
        assertThatThrownBy(() -> client(false, "secret-for-test").generate("context", turns()))
                .isInstanceOfSatisfying(ChatbotException.class, e -> assertThat(e.code()).isEqualTo("CHATBOT_NOT_CONFIGURED"));
        assertThatThrownBy(() -> client(true, "").generate("context", turns())).isInstanceOf(ChatbotException.class);
        assertThat(calls.get()).isZero();
        assertThat(new ChatbotProperties(true, "secret-for-test", "test-model", 12, 100).toString()).doesNotContain("secret-for-test");
    }

    @Test void redactsProviderFailuresAndSignalsTemporaryQuotaErrors() {
        status = 401;
        response = "secret-for-test and upstream details";
        assertThatThrownBy(() -> client(true, "test-key").generate("context", turns()))
                .isInstanceOfSatisfying(ChatbotException.class, e -> {
                    assertThat(e.status()).isEqualTo(503);
                    assertThat(e.getMessage()).doesNotContain("secret-for-test", "upstream");
                });
        status = 429;
        assertThatThrownBy(() -> client(true, "test-key").generate("context", turns()))
                .isInstanceOfSatisfying(ChatbotException.class, e -> assertThat(e.retryAfter()).isEqualTo(30));
    }

    @Test void overloadedProviderSignalsRetryWithoutLeakingDetailsOrRetrying() {
        status = 503;
        response = "secret-for-test and upstream details";
        assertThatThrownBy(() -> client(true, "test-key").generate("context", turns()))
                .isInstanceOfSatisfying(ChatbotException.class, e -> {
                    assertThat(e.code()).isEqualTo("CHATBOT_PROVIDER_BUSY");
                    assertThat(e.retryAfter()).isEqualTo(30);
                    assertThat(e.getMessage()).doesNotContain("secret-for-test", "upstream");
                });
        assertThat(calls.get()).isEqualTo(1);
    }

    @Test void rejectsBlockedTruncatedMalformedAndOversizedResponses() {
        for (String invalid : List.of("not json", "{\"candidates\":[]}",
                "{\"candidates\":[{\"finishReason\":\"MAX_TOKENS\"}]}",
                completion("not structured json"), completion("{\"answer\":\"\",\"actions\":[]}"), "x".repeat(65537))) {
            response = invalid;
            assertThatThrownBy(() -> client(true, "test-key").generate("context", turns())).isInstanceOf(ChatbotException.class);
        }
    }
}
