package com.neora.customer.chatbot;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

@Component
public class ChatbotCatalogContext {
    private final RestClient catalog;
    private final ObjectMapper mapper;

    public ChatbotCatalogContext(@Value("${services.catalog-url:http://localhost:8082}") String url,
                                 ObjectMapper mapper) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(1));
        factory.setReadTimeout(Duration.ofSeconds(2));
        catalog = RestClient.builder().requestFactory(factory).baseUrl(url).build();
        this.mapper = mapper;
    }

    public String read() {
        try {
            var response = catalog.get().uri("/api/v1/products?page=0&size=12").retrieve().body(Map.class);
            if (response == null || !(response.get("content") instanceof List<?> items)) return unavailable();
            var safe = new ArrayList<Map<String, Object>>();
            int length = 0;
            for (var item : items.stream().limit(12).toList()) {
                if (!(item instanceof Map<?, ?> product)) continue;
                var copy = new LinkedHashMap<String, Object>();
                for (String field : List.of("title", "category", "price", "composition", "availableSizes", "colorNames")) {
                    var value = product.get(field);
                    if (value instanceof String text) copy.put(field, text.substring(0, Math.min(text.length(), 150)));
                    else if (value instanceof Number) copy.put(field, value);
                    else if (value instanceof List<?> list) copy.put(field, list.stream()
                            .filter(String.class::isInstance).map(String.class::cast)
                            .map(text -> text.substring(0, Math.min(text.length(), 40))).limit(8).toList());
                }
                String json = mapper.writeValueAsString(copy);
                length += json.length();
                if (length > 6000) break;
                safe.add(copy);
            }
            return mapper.writeValueAsString(safe);
        } catch (RuntimeException failure) {
            return unavailable();
        }
    }

    private String unavailable() {
        return "Catalog hiện chưa tải được. Không suy đoán sản phẩm, giá, size hoặc tồn kho; hướng người dùng mở SHOP.";
    }
}
