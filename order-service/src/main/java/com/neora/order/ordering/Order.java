package com.neora.order.ordering;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** Current order state; lifecycle history/publication belong to OrderEventRepository. */
public record Order(
        String id,
        String userId,
        OrderStatus status,
        InventoryState inventoryState,
        List<OrderItem> items,
        BigDecimal subtotal,
        BigDecimal shippingFee,
        BigDecimal discount,
        BigDecimal total,
        String shippingType,
        String paymentType,
        String recipientName,
        String phone,
        String addressLine,
        String requestFingerprint,
        Instant inventoryClaimedUntil,
        Instant cartClearedAt,
        String trackingNumber,
        String estimatedDelivery,
        Instant createdAt,
        Instant updatedAt,
        String couponCode,
        String inventoryClaimId
) {
    public Order(String id, String userId, OrderStatus status, InventoryState inventoryState,
                 List<OrderItem> items, BigDecimal subtotal, BigDecimal shippingFee, BigDecimal discount,
                 BigDecimal total, String shippingType, String paymentType, String recipientName,
                 String phone, String addressLine, String requestFingerprint, Instant inventoryClaimedUntil,
                 Instant cartClearedAt, String trackingNumber, String estimatedDelivery,
                 Instant createdAt, Instant updatedAt, String couponCode) {
        this(id, userId, status, inventoryState, items, subtotal, shippingFee, discount, total,
                shippingType, paymentType, recipientName, phone, addressLine, requestFingerprint,
                inventoryClaimedUntil, cartClearedAt, trackingNumber, estimatedDelivery, createdAt,
                updatedAt, couponCode, null);
    }

    public Order(String id, String userId, OrderStatus status, InventoryState inventoryState,
                 List<OrderItem> items, BigDecimal subtotal, BigDecimal shippingFee, BigDecimal discount,
                 BigDecimal total, String shippingType, String paymentType, String recipientName,
                 String phone, String addressLine, String requestFingerprint, Instant inventoryClaimedUntil,
                 Instant cartClearedAt, Instant createdAt, Instant updatedAt) {
        this(id, userId, status, inventoryState, items, subtotal, shippingFee, discount, total,
                shippingType, paymentType, recipientName, phone, addressLine, requestFingerprint,
                inventoryClaimedUntil, cartClearedAt, null, null, createdAt, updatedAt, null, null);
    }
}
