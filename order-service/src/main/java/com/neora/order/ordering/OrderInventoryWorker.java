package com.neora.order.ordering;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.time.Instant;
import java.util.List;

@Component
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="app.workers.enabled",havingValue="true",matchIfMissing=true)
public class OrderInventoryWorker {
    private static final Logger log = LoggerFactory.getLogger(OrderInventoryWorker.class);
    private final OrderRepository orders;
    private final RestClient catalog;
    private final RestClient cart;
    private final String internalKey;

    public OrderInventoryWorker(OrderRepository orders, RestClient.Builder builder,
                                @Value("${services.inventory-url:${services.catalog-url:http://localhost:8082}}") String catalogUrl,
                                @Value("${services.cart-url:http://localhost:8083}") String cartUrl,
                                @Value("${app.internal-api-key:change-this-development-internal-key-32-chars}") String internalKey) {
        this.orders = orders;
        this.catalog = builder.clone().baseUrl(catalogUrl).build();
        this.cart = builder.clone().baseUrl(cartUrl).build();
        this.internalKey = internalKey;
    }

    @Scheduled(fixedDelayString = "${app.inventory.poll-ms:5000}")
    public void reconcile() {
        for (Order order : orders.findTop100ByInventoryStateOrderByCreatedAtAsc(InventoryState.PENDING)) {
            reserve(order);
        }
        for (Order order : orders.findTop100ByInventoryStateAndCartClearedAtIsNullOrderByCreatedAtAsc(InventoryState.RESERVED)) {
            clearPurchasedItems(order);
        }
        for (Order order : orders.findTop100ByInventoryStateAndCartClearedAtIsNullOrderByCreatedAtAsc(InventoryState.FINALIZED)) {
            clearPurchasedItems(order);
        }
        for (Order order : orders.findTop100ByInventoryStateOrderByCreatedAtAsc(InventoryState.RELEASE_PENDING)) {
            if (order.inventoryClaimedUntil() == null || !order.inventoryClaimedUntil().isAfter(Instant.now())) {
                releaseStock(order);
            }
        }
        for(Order order:orders.findRejectedNeedingRelease()) closeRejectedBatch(order);
        for (Order order : orders.findTop100ByStatusAndInventoryStateOrderByCreatedAtAsc(
                OrderStatus.DELIVERED, InventoryState.RESERVED)) {
            finalizeStock(order);
        }
    }

    private void reserve(Order order) {
        Instant now = Instant.now();
        String claimId = java.util.UUID.randomUUID().toString();
        if (!orders.claimInventory(order.id(), claimId, now)) return;
        try {
            catalog.post().uri("/internal/inventory/reservations/{orderId}", order.id())
                    .header("X-Internal-Api-Key", internalKey)
                    .body(new LinesRequest(order.items().stream().map(OrderInventoryWorker::line).toList()))
                    .retrieve().toBodilessEntity();
            if(com.neora.order.ordering.OrderPricing.online(order.paymentType())) catalog.post().uri("/internal/inventory/reservations/{id}/deadline",order.id()).header("X-Internal-Api-Key",internalKey).body(java.util.Map.of("expiresAt",orders.paymentDeadline(order.id()))).retrieve().toBodilessEntity();
            if (!orders.confirmInventory(order.id(), claimId, Instant.now())) {
                orders.findById(order.id()).filter(current -> current.status() == OrderStatus.CANCELLED
                                && claimId.equals(current.inventoryClaimId()))
                        .ifPresent(this::releaseStock);
            }
        } catch (RestClientResponseException response) {
            if (response.getStatusCode().value() == 409 || response.getStatusCode().value() == 400
                    || response.getStatusCode().value() == 404) {
                orders.rejectInventory(order.id(), claimId, Instant.now());
            } else {
                retryLater(order.id(), claimId, response);
            }
        } catch (RestClientException response) {
            retryLater(order.id(), claimId, response);
        }
    }

    private void clearPurchasedItems(Order order) {
        if(com.neora.order.ordering.OrderPricing.online(order.paymentType())&&order.status()==OrderStatus.PENDING)return;
        try {
            var items = order.items().stream().filter(item -> item.cartItemId()!=null && !item.cartItemId().isBlank())
                    .map(item -> new PurchasedItem(item.cartItemId(),item.cartItemRevision())).toList();
            cart.post().uri("/internal/cart/consume/{userId}", order.userId())
                    .header("X-Internal-Api-Key", internalKey).body(new CartConsumeRequest(items))
                    .retrieve().toBodilessEntity();
            orders.markCartCleared(order.id(), Instant.now());
        } catch (RestClientException exception) {
            log.warn("Chưa thể dọn các món đã đặt khỏi giỏ cho đơn {}. Sẽ thử lại.", order.id(), exception);
        }
    }

    private void releaseStock(Order order) {
        try {
            catalog.post().uri("/internal/inventory/reservations/{orderId}/release", order.id())
                    .header("X-Internal-Api-Key", internalKey)
                    .body(new LinesRequest(order.items().stream().map(OrderInventoryWorker::line).toList()))
                    .retrieve().toBodilessEntity();
            orders.markInventoryReleased(order.id(), Instant.now());
        } catch (RestClientException exception) {
            orders.retryRelease(order.id());
            log.warn("Chưa thể hoàn tồn kho cho đơn {}. Sẽ thử lại.", order.id(), exception);
        }
    }

    private void finalizeStock(Order order) {
        try {
            catalog.post().uri("/internal/inventory/reservations/{orderId}/finalize", order.id())
                    .header("X-Internal-Api-Key", internalKey)
                    .body(new LinesRequest(order.items().stream().map(OrderInventoryWorker::line).toList()))
                    .retrieve().toBodilessEntity();
            orders.markInventoryFinalized(order.id(), Instant.now());
        } catch (RestClientException exception) {
            log.warn("Chưa thể chốt tồn kho cho đơn {}. Sẽ thử lại.", order.id(), exception);
        }
    }

    private void closeRejectedBatch(Order order) {
        try {
            catalog.post().uri("/internal/inventory/reservations/{orderId}/release",order.id())
                    .header("X-Internal-Api-Key",internalKey)
                    .body(new LinesRequest(order.items().stream().map(OrderInventoryWorker::line).toList()))
                    .retrieve().toBodilessEntity();
            orders.markRejectionReconciled(order.id());
        } catch(RestClientException failure) {
            log.warn("Chưa thể đóng lượt giữ hàng bị từ chối cho đơn {}; sẽ thử lại.",order.id(),failure);
        }
    }

    private void retryLater(String orderId, String claimId, Exception exception) {
        orders.retryInventory(orderId, claimId);
        log.warn("Chưa thể giữ hàng cho đơn {}. Sẽ thử lại.", orderId, exception);
    }

    private static InventoryLine line(OrderItem item) {
        return new InventoryLine(item.productId(), item.selectedSize(), item.selectedColor(), item.quantity(),
                item.flashSaleId(), item.unitPrice());
    }

    private record LinesRequest(List<InventoryLine> lines) {}
    private record InventoryLine(String productId, String size, String color, int quantity,
                                 String flashSaleId, java.math.BigDecimal unitPrice) {}
    private record PurchasedItem(String id,long revision) {}
    private record CartConsumeRequest(List<PurchasedItem> items) {}
}
