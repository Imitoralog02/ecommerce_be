package com.neora.order.payment;

import com.neora.order.ordering.OrderRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

@Component
@ConditionalOnProperty(name="app.workers.enabled",havingValue="true",matchIfMissing=true)
public class OnlinePaymentCoordinator {
    private final JdbcTemplate jdbc;
    private final OrderRepository orders;
    private final OrderPaymentClient payments;
    private final RestClient inventory;
    private final String key;
    private final ObjectMapper json;
    public OnlinePaymentCoordinator(JdbcTemplate jdbc,OrderRepository orders,OrderPaymentClient payments,RestClient.Builder builder,
            @Value("${services.inventory-url:http://localhost:8087}") String inventory,@Value("${app.internal-api-key}") String key,ObjectMapper json){
        this.jdbc=jdbc;this.orders=orders;this.payments=payments;this.inventory=builder.clone().baseUrl(inventory).build();this.key=key;this.json=json;
    }
    @KafkaListener(topics="${app.kafka.payment-topic:payment.lifecycle.v1}",groupId="${PAYMENT_GROUP:order-payment-v1}")
    @Transactional
    public void accept(String body){
        Event event=json.readValue(body,Event.class);
        String id=event.orderId(),type=event.type(),eventId=event.eventId();
        UUID.fromString(eventId);
        var rows=jdbc.queryForList("SELECT * FROM ordering.orders WHERE id=? FOR UPDATE",id);
        if(rows.isEmpty())return;
        var order=rows.getFirst();
        if(event.amount()==null||event.amount().compareTo((BigDecimal)order.get("total"))!=0||!"VND".equals(event.currency()))throw new IllegalArgumentException("Payment event terms do not match order");
        if(jdbc.update("INSERT INTO payment.event_receipts(event_id,order_id) VALUES(?::uuid,?) ON CONFLICT DO NOTHING",eventId,id)==0)return;
        if(!com.neora.order.ordering.OrderPricing.online(order.get("payment_type").toString()))return;
        JsonNode state=payments.status(id);
        var paid=new ArrayList<JsonNode>();for(var attempt:state.path("attempts"))if(attempt.path("status").asString().equals("SUCCEEDED"))paid.add(attempt);
        if(type.equals("PAYMENT_SUCCEEDED")&&!paid.isEmpty()){
            var attempt=paid.getFirst();
            boolean expired=order.get("payment_expires_at")==null||!((java.sql.Timestamp)order.get("payment_expires_at")).toInstant().isAfter(Instant.now());
            if(order.get("status").equals("PENDING")&&order.get("inventory_state").equals("RESERVED")&&!expired){
                inventory.post().uri("/internal/inventory/reservations/{id}/confirm",id).header("X-Internal-Api-Key",key).retrieve().toBodilessEntity();
                jdbc.update("INSERT INTO payment.online_status(order_id,status,amount,currency,attempt_id) VALUES(?,'PAID',?,'VND',?::uuid) ON CONFLICT(order_id) DO UPDATE SET status='PAID',attempt_id=EXCLUDED.attempt_id,updated_at=CURRENT_TIMESTAMP",id,order.get("total"),attempt.path("id").asString());
                orders.actor("SYSTEM","payment-service","PAYMENT_CONFIRMED");
                jdbc.update("UPDATE ordering.orders SET status='CONFIRMED',updated_at=CURRENT_TIMESTAMP WHERE id=? AND status='PENDING'",id);
            }else if(order.get("status").equals("CANCELLED")||(order.get("status").equals("PENDING")&&expired)){payments.refundReview(id,expired?"PAYMENT_AFTER_DEADLINE":"ORDER_CANCELLED");}
        }
        if(type.equals("PAYMENT_REFUNDED")&&paid.isEmpty()){
            jdbc.update("UPDATE payment.online_status SET status='REFUNDED',updated_at=CURRENT_TIMESTAMP WHERE order_id=?",id);
            if(List.of("PENDING","CONFIRMED").contains(order.get("status"))){orders.actor("SYSTEM","payment-service","PAYMENT_REVERSED");jdbc.update("UPDATE ordering.orders SET status='CANCELLED',inventory_state='RELEASE_PENDING',updated_at=CURRENT_TIMESTAMP WHERE id=?",id);}
        }
    }
    @Scheduled(fixedDelayString="${app.payment.expiry-ms:5000}")
    public void expire(){
        for(var row:jdbc.queryForList("SELECT id,user_id FROM ordering.orders WHERE payment_type IN ('SEPAY','SEPAY_SANDBOX') AND status='PENDING' AND payment_expires_at<=CURRENT_TIMESTAMP ORDER BY created_at LIMIT 100"))orders.cancel(row.get("id").toString(),row.get("user_id").toString(),Instant.now());
        for(var row:jdbc.queryForList("SELECT o.id FROM ordering.orders o JOIN payment.online_status p ON p.order_id=o.id WHERE o.status='CANCELLED' AND p.status='PAID' ORDER BY o.created_at LIMIT 100")){
            try{payments.refundReview(row.get("id").toString(),"ORDER_CANCELLED");jdbc.update("UPDATE payment.online_status SET status='REFUND_REVIEW',updated_at=CURRENT_TIMESTAMP WHERE order_id=? AND status='PAID'",row.get("id"));}catch(org.springframework.web.client.RestClientException unavailable){/* Durable cancellation retries on next pass. */}
        }
    }
    public record Event(String eventId,String orderId,String type,BigDecimal amount,String currency){}
}
