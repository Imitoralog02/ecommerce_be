package com.neora.customer.chatbot;

import com.neora.httpguard.AttemptLimiter;
import com.neora.httpguard.HttpGuardPolicy;
import jakarta.servlet.http.HttpServletRequest;
import java.time.LocalDate;
import java.time.ZoneOffset;
import org.springframework.stereotype.Component;

@Component
public class ChatbotRateLimiter {
    private final AttemptLimiter limiter;
    private final HttpGuardPolicy policy;
    private final ChatbotProperties properties;

    public ChatbotRateLimiter(AttemptLimiter limiter, HttpGuardPolicy policy, ChatbotProperties properties) {
        this.limiter = limiter;
        this.policy = policy;
        this.properties = properties;
    }

    public void check(HttpServletRequest request) {
        try {
            String prefix = policy.namespace() + ":chatbot:";
            var perAddress = limiter.acquire(prefix + "ip:" + policy.addresses().resolve(request),
                    properties.requestsPerMinute(), 60);
            if (!perAddress.allowed()) denied(perAddress);
            var daily = limiter.acquire(prefix + "daily:" + LocalDate.now(ZoneOffset.UTC), properties.dailyLimit(), 86400);
            if (!daily.allowed()) denied(daily);
        } catch (ChatbotException failure) {
            throw failure;
        } catch (RuntimeException unavailable) {
            throw new ChatbotException(503, "CHATBOT_LIMITER_UNAVAILABLE",
                    "Trợ lý AI tạm thời chưa sẵn sàng. Vui lòng thử lại sau.", 5);
        }
    }

    private void denied(AttemptLimiter.Decision decision) {
        throw new ChatbotException(429, "CHATBOT_RATE_LIMITED",
                "Đã đạt giới hạn câu hỏi. Vui lòng chờ và thử lại.",
                (int) Math.max(1, Math.min(86400, decision.retryAfterSeconds())));
    }
}
