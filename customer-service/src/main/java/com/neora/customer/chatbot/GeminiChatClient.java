package com.neora.customer.chatbot;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
public class GeminiChatClient {
    private final ChatbotProperties properties;
    private final ObjectMapper mapper;
    private final HttpClient client;
    private final URI endpoint;

    @Autowired
    public GeminiChatClient(ChatbotProperties properties, ObjectMapper mapper) {
        this(properties, mapper, HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build(),
                URI.create("https://generativelanguage.googleapis.com/v1beta/models/"
                        + properties.model() + ":generateContent"));
    }

    GeminiChatClient(ChatbotProperties properties, ObjectMapper mapper, HttpClient client, URI endpoint) {
        this.properties = properties;
        this.mapper = mapper;
        this.client = client;
        this.endpoint = endpoint;
    }

    public void requireConfigured() {
        if (!properties.configured()) {
            throw new ChatbotException(503, "CHATBOT_NOT_CONFIGURED",
                    "Trợ lý AI chưa được bật. Vui lòng thử lại sau hoặc mở Trung tâm trợ giúp.", 0);
        }
    }

    public ChatbotReply generate(String instructions, List<ChatbotRequest.Turn> turns) {
        requireConfigured();
        var contents = turns.stream().map(turn -> Map.of(
                "role", "assistant".equals(turn.role()) ? "model" : "user",
                "parts", List.of(Map.of("text", turn.text())))).toList();
        var schema = Map.of("type", "object", "properties", Map.of(
                "answer", Map.of("type", "string"),
                "actions", Map.of("type", "array", "items", Map.of("type", "string", "enum", ChatbotReply.ALLOWED_ACTIONS))),
                "required", List.of("answer", "actions"), "additionalProperties", false);
        var body = Map.of(
                "systemInstruction", Map.of("parts", List.of(Map.of("text", instructions))),
                "contents", contents,
                "generationConfig", Map.of("maxOutputTokens", 2048,
                        "responseMimeType", "application/json", "responseJsonSchema", schema));
        try {
            var request = HttpRequest.newBuilder(endpoint).timeout(Duration.ofSeconds(30))
                    .header("Content-Type", "application/json")
                    .header("x-goog-api-key", properties.apiKey())
                    .POST(HttpRequest.BodyPublishers.ofByteArray(mapper.writeValueAsBytes(body))).build();
            var response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (var input = response.body()) {
                if (response.statusCode() == 429 || response.statusCode() == 503) {
                    throw new ChatbotException(503, "CHATBOT_PROVIDER_BUSY",
                            "Trợ lý AI đang bận. Vui lòng thử lại sau.", 30);
                }
                if (response.statusCode() != 200) throw ChatbotException.unavailable();
                byte[] bytes = input.readNBytes(65537);
                if (bytes.length > 65536) throw ChatbotException.unavailable();
                var tree = mapper.readTree(bytes);
                var candidates = tree.path("candidates");
                if (!candidates.isArray() || candidates.isEmpty()) throw ChatbotException.unavailable();
                var candidate = candidates.get(0);
                if (!"STOP".equals(candidate.path("finishReason").asString())) throw ChatbotException.unavailable();
                var text = new StringBuilder();
                for (var part : candidate.path("content").path("parts")) {
                    if (!part.path("thought").asBoolean(false) && part.path("text").isString()) {
                        text.append(part.path("text").asString());
                    }
                }
                var result = mapper.readTree(text.toString());
                if (!result.path("answer").isString() || !result.path("actions").isArray()) {
                    throw ChatbotException.unavailable();
                }
                var actions = new ArrayList<String>();
                for (var action : result.path("actions")) {
                    if (action.isString()) actions.add(action.asString());
                }
                return new ChatbotReply(result.path("answer").asString(), actions);
            }
        } catch (ChatbotException failure) {
            throw failure;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw ChatbotException.unavailable();
        } catch (IOException | RuntimeException failure) {
            // Do not expose provider response bodies, credentials, or conversation text.
            throw ChatbotException.unavailable();
        }
    }
}
