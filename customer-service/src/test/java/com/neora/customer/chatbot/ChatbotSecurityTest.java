package com.neora.customer.chatbot;

import com.neora.customer.config.CustomerSecurityConfig;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.MapPropertySource;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import tools.jackson.databind.ObjectMapper;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ChatbotSecurityTest {
    @Configuration @EnableWebSecurity @EnableWebMvc
    static class Setup {
        @Bean ObjectMapper objectMapper() { return new ObjectMapper(); }
        @Bean ChatbotController chatbotController() {
            var service = mock(ChatbotService.class);
            when(service.answer(any())).thenReturn(new ChatbotReply("Chào bạn!", List.of("HELP")));
            return new ChatbotController(service, mock(ChatbotRateLimiter.class));
        }
    }

    @Test void permitsOnlyPublicChatPostWhilePrivateRoutesStayAuthenticated() throws Exception {
        try (var context = new AnnotationConfigWebApplicationContext()) {
            context.setServletContext(new MockServletContext());
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test", Map.of(
                    "app.jwt.secret", "test-chatbot-signing-secret-at-least-32", "app.jwt.ttl", "PT30M")));
            context.register(Setup.class, CustomerSecurityConfig.class);
            context.refresh();
            var mvc = MockMvcBuilders.webAppContextSetup(context)
                    .addFilters(context.getBean(FilterChainProxy.class)).build();
            mvc.perform(post("/api/v1/chatbot/messages").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"messages\":[{\"role\":\"user\",\"text\":\"Chào NÉORA\"}]}"))
                    .andExpect(status().isOk());
            mvc.perform(get("/api/v1/addresses")).andExpect(status().isUnauthorized());
            mvc.perform(post("/api/v1/support/tickets").contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isUnauthorized());
            mvc.perform(post("/api/v1/chatbot/messages/other")).andExpect(status().isUnauthorized());
        }
    }
}
