package com.neora.customer.chatbot;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/chatbot")
public class ChatbotController {
    private final ChatbotService service;
    private final ChatbotRateLimiter limiter;

    public ChatbotController(ChatbotService service, ChatbotRateLimiter limiter) {
        this.service = service;
        this.limiter = limiter;
    }

    @PostMapping("/messages")
    public ResponseEntity<ChatbotReply> message(@Valid @RequestBody ChatbotRequest request,
                                               HttpServletRequest incoming) {
        request.validate();
        service.requireConfigured();
        limiter.check(incoming);
        return ResponseEntity.ok().header("Cache-Control", "no-store").body(service.answer(request));
    }

    @ExceptionHandler(ChatbotException.class)
    ResponseEntity<Map<String, String>> failure(ChatbotException error) {
        var builder = ResponseEntity.status(error.status()).header("Cache-Control", "no-store");
        if (error.retryAfter() > 0) builder.header("Retry-After", String.valueOf(error.retryAfter()));
        return builder.body(Map.of("code", error.code(), "message", error.getMessage()));
    }
}
