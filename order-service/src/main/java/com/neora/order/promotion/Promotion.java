package com.neora.order.promotion;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;

public record Promotion(
        String code,
        String title,
        DiscountType type,
        BigDecimal value,
        BigDecimal minSubtotal,
        BigDecimal maxDiscount,
        Instant startsAt,
        Instant endsAt,
        boolean active,
        Integer maxTotalUses,
        Integer maxUsesPerUser,
        int totalUses,
        Map<String, Integer> usedByUser,
        Map<String, Claim> claims
) {
    public enum DiscountType { PERCENT, FIXED, SHIPPING }

    public record Claim(String userId, Instant claimedAt) {}

    public Promotion(String code, String title, DiscountType type, BigDecimal value,
                     BigDecimal minSubtotal, BigDecimal maxDiscount, Instant startsAt,
                     Instant endsAt, boolean active) {
        this(code, title, type, value, minSubtotal, maxDiscount, startsAt, endsAt,
                active, null, null, 0, Map.of(), Map.of());
    }
}
