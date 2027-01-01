package com.neora.inventory.flashsale;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record FlashSale(String id, String title, Instant startsAt, Instant endsAt,
                        boolean active, List<Offer> offers) {
    public record Offer(String productId, BigDecimal salePrice, Integer quota) {
        public Offer(String productId, BigDecimal salePrice) {
            this(productId, salePrice, null);
        }
    }
}
