package com.neora.customer.chatbot;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

public record ChatbotRequest(@NotEmpty @Size(max = 9) List<@NotNull @Valid Turn> messages) {
    public record Turn(String role, String text) {}

    public void validate() {
        if (messages == null || messages.isEmpty() || messages.size() > 9) invalid();
        int total = 0;
        for (Turn turn : messages) {
            if (turn == null || (!"user".equals(turn.role()) && !"assistant".equals(turn.role()))
                    || turn.text() == null || turn.text().isBlank()
                    || turn.text().length() > ("user".equals(turn.role()) ? 1000 : 6000)) invalid();
            total += turn.text().length();
        }
        if (total > 32000 || !"user".equals(messages.getFirst().role())
                || !"user".equals(messages.getLast().role())) invalid();
    }

    private static void invalid() {
        throw new ChatbotException(400, "CHATBOT_INVALID_MESSAGE",
                "Câu hỏi tối đa 1000 ký tự; lịch sử hội thoại không hợp lệ.", 0);
    }
}
