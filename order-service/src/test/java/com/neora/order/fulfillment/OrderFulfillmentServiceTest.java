package com.neora.order.fulfillment;

import com.neora.order.ordering.*;
import com.neora.order.ordering.OrderRepository;
import com.neora.shared.error.ConflictException;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class OrderFulfillmentServiceTest {
    private final OrderRepository orders = mock(OrderRepository.class);
    private final OrderFulfillmentService service = new OrderFulfillmentService(orders);

    @Test void confirmedOrderCanEnterProcessing() {
        when(orders.findById("order-1")).thenReturn(Optional.of(order(OrderStatus.CONFIRMED)));
        when(orders.advance(eq("order-1"), eq(OrderStatus.CONFIRMED), eq(OrderStatus.PROCESSING), isNull(), isNull(), any()))
                .thenReturn(Optional.of(order(OrderStatus.PROCESSING)));
        assertThat(service.advance("order-1", OrderStatus.PROCESSING, null, null).status()).isEqualTo(OrderStatus.PROCESSING);
    }

    @Test void shippedOrderRequiresTrackingNumberAndCannotSkipProcessing() {
        when(orders.findById("order-1")).thenReturn(Optional.of(order(OrderStatus.CONFIRMED)));
        assertThatThrownBy(() -> service.advance("order-1", OrderStatus.SHIPPED, "TRACK-1", null)).isInstanceOf(ConflictException.class);
        when(orders.findById("order-1")).thenReturn(Optional.of(order(OrderStatus.PROCESSING)));
        assertThatThrownBy(() -> service.advance("order-1", OrderStatus.SHIPPED, null, null)).isInstanceOf(IllegalArgumentException.class);
        verify(orders, never()).advance(anyString(), any(), any(), any(), any(), any());
    }

    private Order order(OrderStatus status) {
        Instant now = Instant.now();
        return new Order(
            "order-1",
            "user-1",
            status,
            InventoryState.RESERVED,
            List.of(),
            BigDecimal.ONE,
            BigDecimal.ZERO,
            BigDecimal.ZERO,
            BigDecimal.ONE,
            "STANDARD",
            "CASH_ON_DELIVERY",
            "Ana",
            "0908123456",
            "12 Nguyễn Huệ",
            "fingerprint",
            null,
            null,
            now,
            now
        );
    }
}
