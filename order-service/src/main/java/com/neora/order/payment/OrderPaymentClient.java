package com.neora.order.payment;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import java.util.Map;
import java.math.BigDecimal;

@Component
public class OrderPaymentClient {
    private final RestClient client;
    private final String key;
    public OrderPaymentClient(RestClient.Builder builder,@Value("${services.payment-url:http://localhost:8088}") String url,@Value("${app.internal-api-key}") String key){this.client=builder.clone().baseUrl(url).build();this.key=key;}
    public void requireSandbox(){requireMethod("SEPAY_SANDBOX");}
    public void requireMethod(String method){
        var enabled=client.get().uri("/internal/payments/methods").header("X-Internal-Api-Key",key).retrieve().body(JsonNode.class);
        if(enabled==null||!enabled.path("SEPAY".equals(method)?"sepay":"sepaySandbox").asBoolean())throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,"Requested SePay payment method is not configured");
    }
    public CodPaymentService.Payment cod(String id){return client.get().uri("/internal/payments/orders/{id}/cod",id).header("X-Internal-Api-Key",key).retrieve().body(CodPaymentService.Payment.class);}
    public CodPaymentService.Payment collect(String id,BigDecimal amount,String reference,String actor){return client.post().uri("/internal/payments/orders/{id}/cod/collect",id).header("X-Internal-Api-Key",key).body(Map.of("amount",amount,"reference",reference,"actor",actor)).retrieve().body(CodPaymentService.Payment.class);}
    public JsonNode status(String id){return client.get().uri("/internal/payments/orders/{id}",id).header("X-Internal-Api-Key",key).retrieve().body(JsonNode.class);}
    public void refundReview(String id,String reason){client.post().uri("/internal/payments/orders/{id}/refund-review",id).header("X-Internal-Api-Key",key).body(Map.of("reason",reason)).retrieve().toBodilessEntity();}
}
