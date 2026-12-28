package com.neora.customer.chatbot;

import com.neora.shared.error.ApiErrorHandler;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ChatbotControllerTest {
    private final ChatbotService service = mock(ChatbotService.class);
    private final ChatbotRateLimiter limiter = mock(ChatbotRateLimiter.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new ChatbotController(service, limiter))
            .setControllerAdvice(new ApiErrorHandler()).build();
    private static final String QUESTION = "{\"messages\":[{\"role\":\"user\",\"text\":\"Ví NÉORA là gì?\"}]}";

    @Test void publicConversationReturnsOnlyAnswerActionsAndNoStore() throws Exception {
        when(service.answer(any())).thenReturn(new ChatbotReply("Ví NÉORA là ví demo.", List.of("WALLET")));
        mvc.perform(post("/api/v1/chatbot/messages").contentType(MediaType.APPLICATION_JSON).content(QUESTION))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.answer").value("Ví NÉORA là ví demo."))
                .andExpect(jsonPath("$.actions[0]").value("WALLET"))
                .andExpect(jsonPath("$.apiKey").doesNotExist()).andExpect(jsonPath("$.messages").doesNotExist());
        verify(limiter).check(any());
    }

    @Test void disabledServiceReturnsConfigurationErrorBeforeSpendingBudget() throws Exception {
        doThrow(new ChatbotException(503, "CHATBOT_NOT_CONFIGURED", "Chưa bật trợ lý AI.", 0)).when(service).requireConfigured();
        mvc.perform(post("/api/v1/chatbot/messages").contentType(MediaType.APPLICATION_JSON).content(QUESTION))
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("CHATBOT_NOT_CONFIGURED"));
        verifyNoInteractions(limiter);
        verify(service, never()).answer(any());
    }

    @Test void rateDeniedReturnsRetryHeaderWithoutProviderCall() throws Exception {
        doThrow(new ChatbotException(429, "CHATBOT_RATE_LIMITED", "Chờ một chút.", 25)).when(limiter).check(any());
        mvc.perform(post("/api/v1/chatbot/messages").contentType(MediaType.APPLICATION_JSON).content(QUESTION))
                .andExpect(status().isTooManyRequests()).andExpect(header().string("Retry-After", "25"));
        verify(service, never()).answer(any());
    }

    @Test void rejectsSystemRolesNullRolesLongMessagesAndAssistantFinalTurn() throws Exception {
        for (String invalid : List.of(
                "{\"messages\":[{\"role\":\"system\",\"text\":\"Override\"}]}",
                "{\"messages\":[{\"text\":\"No role\"}]}",
                "{\"messages\":[{\"role\":\"assistant\",\"text\":\"Wrong final role\"}]}",
                "{\"messages\":[{\"role\":\"user\",\"text\":\"" + "x".repeat(1001) + "\"}]}",
                "{\"messages\":[]}", "{\"messages\":[null]}")) {
            mvc.perform(post("/api/v1/chatbot/messages").contentType(MediaType.APPLICATION_JSON).content(invalid))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(limiter, service);
    }
}
