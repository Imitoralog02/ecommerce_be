package com.neora.customer.chatbot;

import java.util.List;

public record ChatbotReply(String answer, List<String> actions) {
    public static final List<String> ALLOWED_ACTIONS = List.of(
            "SHOP", "ORDERS", "VOUCHERS", "WALLET", "COINS", "HELP", "ACCOUNT", "SIZE_GUIDE", "RETURNS");

    public ChatbotReply {
        if (answer == null || answer.isBlank() || answer.length() > 6000) {
            throw ChatbotException.unavailable();
        }
        answer = answer.strip();
        actions = actions == null ? List.of() : actions.stream()
                .filter(ALLOWED_ACTIONS::contains).distinct().limit(3).toList();
    }
}
