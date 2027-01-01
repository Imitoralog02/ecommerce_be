package com.neora.payment;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
import java.util.*;
import java.util.concurrent.TimeUnit;

@Component
@ConditionalOnProperty(name="app.workers.enabled",havingValue="true",matchIfMissing=true)
public class PaymentOutbox {
    private final JdbcTemplate jdbc;
    private final KafkaTemplate<String,String> kafka;
    private final ObjectMapper json;
    private final String topic;
    public PaymentOutbox(JdbcTemplate jdbc,KafkaTemplate<String,String> kafka,ObjectMapper json,@Value("${app.kafka.payment-topic:payment.lifecycle.v1}") String topic){this.jdbc=jdbc;this.kafka=kafka;this.json=json;this.topic=topic;}
    @Scheduled(fixedDelayString="${app.payment.outbox-ms:2000}")
    public void publish(){
        UUID claim=UUID.randomUUID();
        var rows=jdbc.queryForList("""
                WITH pending AS (
                 SELECT o.id FROM payment.outbox o WHERE published_at IS NULL
                  AND (next_attempt_at IS NULL OR next_attempt_at<=CURRENT_TIMESTAMP)
                  AND (claimed_until IS NULL OR claimed_until<CURRENT_TIMESTAMP)
                  AND NOT EXISTS(SELECT 1 FROM payment.outbox older WHERE older.order_id=o.order_id
                    AND older.published_at IS NULL AND (older.created_at,older.id)<(o.created_at,o.id))
                 ORDER BY o.created_at,o.id LIMIT 20 FOR UPDATE SKIP LOCKED
                ) UPDATE payment.outbox SET claim_id=?,claimed_until=CURRENT_TIMESTAMP+interval '30 seconds'
                WHERE id IN(SELECT id FROM pending) RETURNING id,order_id,payload::text
                """,claim);
        for(var row:rows){
            try{
                kafka.send(topic,row.get("order_id").toString(),row.get("payload").toString()).get(10,TimeUnit.SECONDS);
                jdbc.update("UPDATE payment.outbox SET published_at=CURRENT_TIMESTAMP,claim_id=NULL,claimed_until=NULL WHERE id=? AND claim_id=?",row.get("id"),claim);
            }catch(Exception failure){
                jdbc.update("UPDATE payment.outbox SET attempts=attempts+1,next_attempt_at=CURRENT_TIMESTAMP+interval '10 seconds',claim_id=NULL,claimed_until=NULL WHERE id=? AND claim_id=?",row.get("id"),claim);
                if(failure instanceof InterruptedException){Thread.currentThread().interrupt();return;}
            }
        }
    }
}
