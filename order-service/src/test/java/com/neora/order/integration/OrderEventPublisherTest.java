package com.neora.order.integration;

import com.neora.events.OrderEvent;
import com.neora.events.OrderEventType;
import com.neora.order.ordering.OrderEventRepository;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class OrderEventPublisherTest {
    @SuppressWarnings("unchecked")
    private final KafkaTemplate<String,OrderEvent> kafka=mock(KafkaTemplate.class);
    private final OrderEventRepository events=mock(OrderEventRepository.class);
    private final OrderEventPublisher publisher=new OrderEventPublisher(kafka,events,"order.lifecycle.v1");
    private final OrderEventRepository.Claim claim=new OrderEventRepository.Claim("lease",new OrderEvent(
            "ORDER_CONFIRMED:order",OrderEventType.ORDER_CONFIRMED,"order","user","CONFIRMED",BigDecimal.TEN,Instant.now()));

    @Test void brokerAcknowledgementCompletesOnlyClaimedEvent() {
        when(events.claimPending()).thenReturn(List.of(claim));
        when(kafka.send(anyString(),anyString(),any())).thenReturn(CompletableFuture.completedFuture(null));
        publisher.publishPending();
        verify(kafka).send("order.lifecycle.v1","order",claim.event());
        verify(events).acknowledge(claim);
        verify(events,never()).retry(any());
    }
    @Test void lostAcknowledgementSchedulesRetryWithoutMarkingPublished() {
        when(events.claimPending()).thenReturn(List.of(claim));
        when(kafka.send(anyString(),anyString(),any())).thenReturn(CompletableFuture.failedFuture(new RuntimeException("broker")));
        publisher.publishPending();
        verify(events).retry(claim);
        verify(events,never()).acknowledge(any());
    }
}
