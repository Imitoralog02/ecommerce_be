package com.neora.order.integration;

import com.neora.events.OrderEvent;
import com.neora.order.ordering.OrderEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import java.util.concurrent.TimeUnit;

@Component
@ConditionalOnProperty(name="app.workers.enabled",havingValue="true",matchIfMissing=true)
public class OrderEventPublisher {
    private static final Logger log=LoggerFactory.getLogger(OrderEventPublisher.class);
    private final KafkaTemplate<String,OrderEvent> kafka;
    private final OrderEventRepository events;
    private final String topic;
    public OrderEventPublisher(KafkaTemplate<String,OrderEvent> kafka,OrderEventRepository events,
                               @Value("${app.kafka.order-topic:order.lifecycle.v1}") String topic) {
        this.kafka=kafka; this.events=events; this.topic=topic;
    }
    @Scheduled(fixedDelayString="${app.kafka.outbox-poll-ms:5000}")
    public void publishPending() {
        for(var claim:events.claimPending()) {
            try {
                kafka.send(topic,claim.event().orderId(),claim.event()).get(10,TimeUnit.SECONDS);
                events.acknowledge(claim);
            } catch(Exception failure) {
                events.retry(claim);
                log.warn("Event {} chưa phát thành công; sẽ thử lại.",claim.event().eventId(),failure);
                if(failure instanceof InterruptedException) { Thread.currentThread().interrupt(); return; }
            }
        }
    }
}
