package com.neora.customer.chatbot;

public class ChatbotException extends RuntimeException {
    private final int status;
    private final String code;
    private final int retryAfter;

    public ChatbotException(int status, String code, String message, int retryAfter) {
        super(message);
        this.status = status;
        this.code = code;
        this.retryAfter = retryAfter;
    }
    public int status() { return status; }
    public String code() { return code; }
    public int retryAfter() { return retryAfter; }

    static ChatbotException unavailable() {
        return new ChatbotException(503, "CHATBOT_UNAVAILABLE",
                "Chưa kết nối được với trợ lý AI. Vui lòng thử lại sau.", 10);
    }
}
