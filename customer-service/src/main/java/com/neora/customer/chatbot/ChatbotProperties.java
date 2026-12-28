package com.neora.customer.chatbot;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("app.chatbot")
public record ChatbotProperties(boolean enabled, String apiKey, String model,
                                int requestsPerMinute, int dailyLimit) {
    public ChatbotProperties {
        apiKey = apiKey == null ? "" : apiKey.strip();
        model = model == null ? "" : model.strip();
        if (!model.matches("[A-Za-z0-9][A-Za-z0-9._-]{1,79}")) {
            throw new IllegalArgumentException("Invalid chatbot model ID");
        }
        if (requestsPerMinute < 1 || requestsPerMinute > 60 || dailyLimit < 1 || dailyLimit > 10000) {
            throw new IllegalArgumentException("Invalid chatbot request budget");
        }
    }

    public boolean configured() { return enabled && !apiKey.isBlank(); }

    @Override public String toString() {
        return "ChatbotProperties[enabled=" + enabled + ", model=" + model + "]";
    }
}
