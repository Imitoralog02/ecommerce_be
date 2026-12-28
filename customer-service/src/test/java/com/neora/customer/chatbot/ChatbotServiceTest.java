package com.neora.customer.chatbot;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ChatbotServiceTest {
    @Test void sendsConfirmedKnowledgeAndSanitizedPublicCatalogWithoutPrivateAccountData() throws Exception {
        var gemini = mock(GeminiChatClient.class);
        var catalog = mock(ChatbotCatalogContext.class);
        when(catalog.read()).thenReturn("[{\"title\":\"Áo sơ mi\",\"price\":399000}]");
        when(gemini.generate(anyString(), anyList())).thenReturn(new ChatbotReply("Xem ví demo.", List.of("WALLET")));
        var service = new ChatbotService(gemini, catalog);
        service.answer(new ChatbotRequest(List.of(new ChatbotRequest.Turn("user", "Kích hoạt ví thế nào?"))));
        var prompt = ArgumentCaptor.forClass(String.class);
        verify(gemini).generate(prompt.capture(), anyList());
        assertThat(prompt.getValue()).contains("100.000đ", "100 xu", "DEMO", "PUBLIC_CATALOG_DATA", "Áo sơ mi")
                .contains("không có quyền thao tác tài khoản", "Không bịa chính sách");
    }

    @Test void catalogReadsOnlyPublicProductsAndDropsUnexpectedFields() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var auth = new AtomicReference<String>();
        server.createContext("/api/v1/products", exchange -> {
            auth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            byte[] body = "{\"content\":[{\"title\":\"Áo sơ mi\",\"price\":399000,\"availableSizes\":[\"M\"],\"secret\":\"must-not-forward\"}]}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try {
            var catalog = new ChatbotCatalogContext("http://127.0.0.1:" + server.getAddress().getPort(), new ObjectMapper());
            assertThat(catalog.read()).contains("Áo sơ mi", "399000").doesNotContain("secret", "must-not-forward");
            assertThat(auth.get()).isNull();
        } finally { server.stop(0); }
    }

    @Test void unavailableCatalogDoesNotInventProducts() {
        var catalog = new ChatbotCatalogContext("http://127.0.0.1:1", new ObjectMapper());
        assertThat(catalog.read()).contains("chưa tải được", "Không suy đoán");
    }
}
