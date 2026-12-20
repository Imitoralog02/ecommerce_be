package com.neora.order.ordering;

import com.neora.order.ordering.*;
import com.neora.shared.error.ConflictException;
import com.neora.shared.error.NotFoundException;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class OrderCancellationServiceTest {
    private final OrderRepository orders = mock(OrderRepository.class);
    private final OrderCancellationService service = new OrderCancellationService(orders);

    @Test void confirmedOrderMovesToReleasePending() {
        when(orders.findByIdAndUserId("order-1", "user-1")).thenReturn(Optional.of(order(OrderStatus.CONFIRMED, InventoryState.RESERVED)));
        when(orders.cancel(eq("order-1"), eq("user-1"), any())).thenReturn(Optional.of(order(OrderStatus.CANCELLED, InventoryState.RELEASE_PENDING)));
        var response = service.cancel("user-1", "order-1");
        assertThat(response.status()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(response.inventoryState()).isEqualTo(InventoryState.RELEASE_PENDING);
    }

    @Test void alreadyCancelledRequestIsIdempotent() {
        when(orders.findByIdAndUserId("order-1", "user-1")).thenReturn(Optional.of(order(OrderStatus.CANCELLED, InventoryState.RELEASED)));
        service.cancel("user-1", "order-1");
        verify(orders, never()).cancel(anyString(), anyString(), any());
    }

    @Test void shippedOrderCannotBeCancelled() {
        when(orders.findByIdAndUserId("order-1", "user-1")).thenReturn(Optional.of(order(OrderStatus.SHIPPED, InventoryState.RESERVED)));
        assertThatThrownBy(() -> service.cancel("user-1", "order-1")).isInstanceOf(ConflictException.class);
        verify(orders, never()).cancel(anyString(), anyString(), any());
    }

    @Test void userCannotCancelAnotherUsersOrder() {
        assertThatThrownBy(() -> service.cancel("other-user", "order-1")).isInstanceOf(NotFoundException.class);
    }

    private Order order(OrderStatus status, InventoryState state) {
        Instant now = Instant.now();
        return new Order(
            "order-1",
            "user-1",
            status,
            state,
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
