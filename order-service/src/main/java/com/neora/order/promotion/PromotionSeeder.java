package com.neora.order.promotion;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;
import org.springframework.dao.DuplicateKeyException;

import java.math.BigDecimal;
import java.util.Map;

@Component
public class PromotionSeeder implements CommandLineRunner {
    private final PromotionRepository promotions;
    private final boolean enabled;

    public PromotionSeeder(PromotionRepository promotions,
                           @Value("${app.promotion.seed-demo:false}") boolean enabled) {
        this.promotions = promotions;
        this.enabled = enabled;
    }

    @Override
    public void run(String... args) {
        if (!enabled) return;
        insertIfAbsent(demo("NEORA10", "Giảm 10%", Promotion.DiscountType.PERCENT,
                BigDecimal.TEN, BigDecimal.valueOf(200_000), BigDecimal.valueOf(100_000),
                null, null, true));
        insertIfAbsent(demo("NEORA30K", "Giảm 30.000đ", Promotion.DiscountType.FIXED,
                BigDecimal.valueOf(30_000), BigDecimal.valueOf(299_000), null,
                null, null, true));
        insertIfAbsent(demo("FREESHIP", "Miễn phí giao hàng", Promotion.DiscountType.SHIPPING,
                BigDecimal.valueOf(30_000), BigDecimal.ZERO, null,
                null, null, true));
    }

    private Promotion demo(String code, String title, Promotion.DiscountType type,
                           BigDecimal value, BigDecimal minSubtotal, BigDecimal maxDiscount,
                           java.time.Instant startsAt, java.time.Instant endsAt, boolean active) {
        return new Promotion(code, title, type, value, minSubtotal, maxDiscount,
                startsAt, endsAt, active, 1_000, 1, 0, Map.of(), Map.of());
    }

    private void insertIfAbsent(Promotion promotion) {
        if (promotions.existsById(promotion.code())) return;
        try {
            promotions.insert(promotion);
        } catch (DuplicateKeyException ignored) {
            // Another instance inserted the same demo promotion.
        }
    }

}
