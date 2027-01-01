package com.neora.payment;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import java.math.BigDecimal;
import java.time.Instant;

@Component
public class OrderContextClient {
    private final RestClient client;
    private final String key;
    public OrderContextClient(RestClient.Builder builder,@Value("${services.order-url}") String url,@Value("${app.internal-api-key}") String key){this.client=builder.clone().baseUrl(url).build();this.key=key;}
    public Context get(String id){
        return client.get().uri("/internal/orders/{id}/payment-context",id).header("X-Internal-Api-Key",key).retrieve().body(Context.class);
    }
    public record Context(String orderId,String userId,BigDecimal amount,String currency,String method,String status,String inventoryState,Instant expiresAt){}
}
