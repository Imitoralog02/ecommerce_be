package com.neora.order.ordering;

import com.neora.order.ordering.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class OrderInventoryWorkerTest {
    private static final String ID = "ord_" + "a".repeat(64);
    private OrderRepository orders;
    private OrderInventoryWorker worker;
    private MockRestServiceServer server;

    @BeforeEach void setup() {
        orders = mock(OrderRepository.class);
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        worker = new OrderInventoryWorker(orders, builder, "http://catalog", "http://cart", "secret".repeat(6));
    }

    private void pending() {
        when(orders.findTop100ByInventoryStateOrderByCreatedAtAsc(InventoryState.PENDING))
                .thenReturn(List.of(order(InventoryState.PENDING, OrderStatus.PENDING)));
        when(orders.claimInventory(eq(ID), anyString(), any())).thenReturn(true);
        when(orders.confirmInventory(eq(ID), anyString(), any())).thenReturn(true);
    }

    @Test void reservesStockBeforeConfirmingOrderWithSameClaimId() {
        pending();
        server.expect(requestTo("http://catalog/internal/inventory/reservations/" + ID)).andRespond(withNoContent());
        worker.reconcile();
        var claim = ArgumentCaptor.forClass(String.class);
        verify(orders).claimInventory(eq(ID), claim.capture(), any());
        assertThat(claim.getValue()).isNotBlank();
        verify(orders).confirmInventory(eq(ID), eq(claim.getValue()), any());
        server.verify();
    }

    @Test void outOfStockCancelsOrder() {
        pending();
        server.expect(requestTo("http://catalog/internal/inventory/reservations/" + ID)).andRespond(withStatus(HttpStatus.CONFLICT));
        worker.reconcile();
        verify(orders).rejectInventory(eq(ID), anyString(), any());
        verify(orders, never()).confirmInventory(anyString(), anyString(), any());
        server.verify();
    }

    @Test void catalogOutageLeavesOrderPendingForRetry() {
        pending();
        server.expect(requestTo("http://catalog/internal/inventory/reservations/" + ID)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        worker.reconcile();
        verify(orders).retryInventory(eq(ID), anyString());
        verify(orders, never()).rejectInventory(anyString(), anyString(), any());
        server.verify();
    }

    @Test void cancelledOrderReleasesReservedStock() {
        when(orders.findTop100ByInventoryStateOrderByCreatedAtAsc(InventoryState.RELEASE_PENDING))
                .thenReturn(List.of(order(InventoryState.RELEASE_PENDING, OrderStatus.CANCELLED)));
        server.expect(requestTo("http://catalog/internal/inventory/reservations/" + ID + "/release")).andRespond(withNoContent());
        worker.reconcile();
        verify(orders).markInventoryReleased(eq(ID), any());
        server.verify();
    }

    @Test void cancellationDuringReservationStillReleasesStock() {
        pending();
        var claim = new java.util.concurrent.atomic.AtomicReference<String>();
        when(orders.claimInventory(eq(ID), anyString(), any())).thenAnswer(call -> {
            claim.set(call.getArgument(1)); return true;
        });
        when(orders.confirmInventory(eq(ID), anyString(), any())).thenReturn(false);
        Order cancelled = mock(Order.class);
        when(cancelled.id()).thenReturn(ID);
        when(cancelled.status()).thenReturn(OrderStatus.CANCELLED);
        when(cancelled.inventoryClaimId()).thenAnswer(call -> claim.get());
        when(cancelled.items()).thenReturn(order(InventoryState.PENDING, OrderStatus.PENDING).items());
        when(orders.findById(ID)).thenReturn(Optional.of(cancelled));
        server.expect(requestTo("http://catalog/internal/inventory/reservations/" + ID)).andRespond(withNoContent());
        server.expect(requestTo("http://catalog/internal/inventory/reservations/" + ID + "/release")).andRespond(withNoContent());
        worker.reconcile();
        verify(orders).markInventoryReleased(eq(ID), any());
        server.verify();
    }

    @Test void staleWorkerDoesNotReleaseReservationOwnedByNewClaim() {
        pending();
        when(orders.confirmInventory(eq(ID), anyString(), any())).thenReturn(false);
        Order cancelled = mock(Order.class);
        when(cancelled.status()).thenReturn(OrderStatus.CANCELLED);
        when(cancelled.inventoryClaimId()).thenReturn("new-claim");
        when(orders.findById(ID)).thenReturn(Optional.of(cancelled));
        server.expect(requestTo("http://catalog/internal/inventory/reservations/" + ID)).andRespond(withNoContent());
        worker.reconcile();
        verify(orders, never()).markInventoryReleased(anyString(), any());
        server.verify();
    }

    @Test void releaseWaitsWhileReservationAttemptOwnsLease() {
        Order leased = mock(Order.class);
        when(leased.inventoryClaimedUntil()).thenReturn(Instant.now().plusSeconds(30));
        when(orders.findTop100ByInventoryStateOrderByCreatedAtAsc(InventoryState.RELEASE_PENDING)).thenReturn(List.of(leased));
        worker.reconcile();
        verify(orders, never()).markInventoryReleased(anyString(), any());
        server.verify();
    }

    @Test void confirmedOrderRemovesOnlyOriginalCartIds() {
        when(orders.findTop100ByInventoryStateAndCartClearedAtIsNullOrderByCreatedAtAsc(InventoryState.RESERVED))
                .thenReturn(List.of(order(InventoryState.RESERVED, OrderStatus.CONFIRMED)));
        server.expect(requestTo("http://cart/internal/cart/consume/user-1"))
                .andExpect(content().json("{\"items\":[{\"id\":\"cart-1\",\"revision\":0}]}")).andRespond(withNoContent());
        worker.reconcile();
        verify(orders).markCartCleared(eq(ID), any());
        server.verify();
    }

    @Test void cartOutageKeepsConfirmedOrderForNextReconcile() {
        when(orders.findTop100ByInventoryStateAndCartClearedAtIsNullOrderByCreatedAtAsc(InventoryState.RESERVED))
                .thenReturn(List.of(order(InventoryState.RESERVED, OrderStatus.CONFIRMED)));
        server.expect(requestTo("http://cart/internal/cart/consume/user-1")).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        server.expect(requestTo("http://cart/internal/cart/consume/user-1")).andRespond(withNoContent());
        worker.reconcile();
        verify(orders, never()).markCartCleared(anyString(), any());
        worker.reconcile();
        verify(orders).markCartCleared(eq(ID), any());
        server.verify();
    }

    @Test void deliveredOrderFinalizesStock() {
        when(orders.findTop100ByStatusAndInventoryStateOrderByCreatedAtAsc(OrderStatus.DELIVERED, InventoryState.RESERVED))
                .thenReturn(List.of(order(InventoryState.RESERVED, OrderStatus.DELIVERED)));
        server.expect(requestTo("http://catalog/internal/inventory/reservations/" + ID + "/finalize")).andRespond(withNoContent());
        worker.reconcile();
        verify(orders).markInventoryFinalized(eq(ID), any());
        server.verify();
    }

    @Test void finalizedOrderCanStillClearPurchasedCartItems() {
        when(orders.findTop100ByInventoryStateAndCartClearedAtIsNullOrderByCreatedAtAsc(InventoryState.FINALIZED))
                .thenReturn(List.of(order(InventoryState.FINALIZED, OrderStatus.DELIVERED)));
        server.expect(requestTo("http://cart/internal/cart/consume/user-1")).andRespond(withNoContent());
        worker.reconcile();
        verify(orders).markCartCleared(eq(ID), any());
        server.verify();
    }

    @Test void failedFinalizeLeavesDeliveredReservationForRetry() {
        when(orders.findTop100ByStatusAndInventoryStateOrderByCreatedAtAsc(OrderStatus.DELIVERED, InventoryState.RESERVED))
                .thenReturn(List.of(order(InventoryState.RESERVED, OrderStatus.DELIVERED)));
        server.expect(requestTo("http://catalog/internal/inventory/reservations/" + ID + "/finalize")).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        worker.reconcile();
        verify(orders, never()).markInventoryFinalized(anyString(), any());
        server.verify();
    }

    private Order order(InventoryState state, OrderStatus status) {
        Instant now = Instant.now();
        OrderItem item = new OrderItem("cart-1", "product-1", "Đầm", "dress.jpg", "M", "Đen", 1, BigDecimal.valueOf(100), BigDecimal.valueOf(100));
        return new Order(
            ID,
            "user-1",
            status,
            state,
            List.of(item),
            BigDecimal.valueOf(100),
            BigDecimal.ZERO,
            BigDecimal.ZERO,
            BigDecimal.valueOf(100),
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
