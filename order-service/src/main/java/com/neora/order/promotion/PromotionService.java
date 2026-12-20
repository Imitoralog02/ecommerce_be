package com.neora.order.promotion;

import com.neora.order.ordering.OrderQuoteResponse;
import com.neora.order.ordering.OrderPricing;
import com.neora.order.ordering.Order;
import com.neora.order.ordering.OrderStatus;
import com.neora.order.ordering.OrderRepository;
import com.neora.shared.error.ConflictException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Value;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Locale;
import java.util.List;
import java.util.Map;

@Service
public class PromotionService {
    private final PromotionRepository promotions;
    private final OrderRepository orders;
    @Value("${app.workers.enabled:true}") private boolean workersEnabled=true;

    @Autowired
    public PromotionService(PromotionRepository promotions, OrderRepository orders) {
        this.promotions = promotions;
        this.orders = orders;
    }

    public PromotionService(PromotionRepository promotions) {
        this(promotions, null);
    }

    public OrderQuoteResponse quote(BigDecimal subtotal, String shippingType, String couponCode) {
        return quote(null, subtotal, shippingType, couponCode);
    }

    public OrderQuoteResponse quote(String userId, BigDecimal subtotal, String shippingType, String couponCode) {
        OrderQuoteResponse base = OrderPricing.quote(subtotal, shippingType, null);
        if (couponCode == null || couponCode.isBlank()) return base;
        String code = normalize(couponCode);
        Promotion promotion = promotions.findById(code)
                .orElseThrow(() -> new IllegalArgumentException("Mã ưu đãi không tồn tại"));
        if (userId != null) ensureQuota(promotion, userId);
        return apply(base, promotion, Instant.now());
    }

    public List<PromotionResponse> list(String userId) {
        Instant now = Instant.now();
        return promotions.findAll().stream()
                .filter(promotion -> promotion.active()
                        && (promotion.startsAt() == null || !now.isBefore(promotion.startsAt()))
                        && (promotion.endsAt() == null || now.isBefore(promotion.endsAt())))
                .map(promotion -> new PromotionResponse(promotion.code(), promotion.title(), promotion.type(),
                        promotion.value(), promotion.minSubtotal(), promotion.maxDiscount(), promotion.endsAt(),
                        hasQuota(promotion, userId), remaining(promotion, userId)))
                .toList();
    }

    public boolean claim(String userId, String orderId, String couponCode) {
        if (couponCode == null || couponCode.isBlank()) return false;
        return promotions.claim(normalize(couponCode), userId, orderId, Instant.now());
    }

    public OrderQuoteResponse quoteForCheckout(String userId,BigDecimal subtotal,String shippingType,String couponCode) {
        if(couponCode==null || couponCode.isBlank()) return OrderPricing.quote(subtotal,shippingType,null);
        Promotion promotion=promotions.lock(normalize(couponCode))
                .orElseThrow(() -> new IllegalArgumentException("Mã ưu đãi không tồn tại"));
        ensureQuota(promotion,userId);
        return apply(OrderPricing.quote(subtotal,shippingType,null),promotion,Instant.now());
    }

    public void release(String userId, String orderId, String couponCode) {
        if (couponCode == null || couponCode.isBlank()) return;
        promotions.release(normalize(couponCode), userId, orderId);
    }

    @Scheduled(fixedDelayString = "${app.promotion.reconcile-ms:30000}")
    public void reconcile() {
        if(!workersEnabled) return;
        Instant orphanCutoff = Instant.now().minusSeconds(300);
        for (Promotion promotion : promotions.findAll()) {
            if (promotion.claims() == null) continue;
            for (Map.Entry<String, Promotion.Claim> entry : promotion.claims().entrySet()) {
                Order order = orders.findById(entry.getKey()).orElse(null);
                if (order == null && entry.getValue().claimedAt() != null
                        && entry.getValue().claimedAt().isBefore(orphanCutoff)
                        || order != null && (order.status() == OrderStatus.CANCELLED
                        || order.status() == OrderStatus.ABANDONED)) {
                    release(entry.getValue().userId(), entry.getKey(), promotion.code());
                }
            }
        }
    }

    private static String normalize(String code) {
        return code.trim().toUpperCase(Locale.ROOT);
    }

    private static void ensureQuota(Promotion promotion, String userId) {
        if (!hasQuota(promotion, userId)) {
            throw new ConflictException("Mã ưu đãi đã hết lượt sử dụng cho tài khoản này");
        }
    }

    private static boolean hasQuota(Promotion promotion, String userId) {
        return (promotion.maxTotalUses() == null || promotion.totalUses() < promotion.maxTotalUses())
                && (promotion.maxUsesPerUser() == null || promotion.usedByUser() == null
                || promotion.usedByUser().getOrDefault(userId, 0) < promotion.maxUsesPerUser());
    }

    private static Integer remaining(Promotion promotion, String userId) {
        int used = promotion.usedByUser() == null ? 0 : promotion.usedByUser().getOrDefault(userId, 0);
        Integer userRemaining = promotion.maxUsesPerUser() == null ? null
                : Math.max(0, promotion.maxUsesPerUser() - used);
        Integer totalRemaining = promotion.maxTotalUses() == null ? null
                : Math.max(0, promotion.maxTotalUses() - promotion.totalUses());
        if (userRemaining == null) return totalRemaining;
        if (totalRemaining == null) return userRemaining;
        return Math.min(userRemaining, totalRemaining);
    }

    static OrderQuoteResponse apply(OrderQuoteResponse base, Promotion promotion, Instant now) {
        if (!promotion.active() || promotion.startsAt() != null && now.isBefore(promotion.startsAt())
                || promotion.endsAt() != null && !now.isBefore(promotion.endsAt())) {
            throw new IllegalArgumentException("Mã ưu đãi đã hết hạn hoặc chưa có hiệu lực");
        }
        if (promotion.minSubtotal() != null && base.subtotal().compareTo(promotion.minSubtotal()) < 0) {
            throw new IllegalArgumentException("Đơn hàng chưa đạt giá trị tối thiểu của mã ưu đãi");
        }
        if (promotion.type() == null || promotion.value() == null || promotion.value().signum() <= 0) {
            throw new IllegalArgumentException("Cấu hình mã ưu đãi không hợp lệ");
        }
        BigDecimal discount = switch (promotion.type()) {
            case FIXED -> promotion.value().min(base.subtotal());
            case SHIPPING -> promotion.value().min(base.shippingFee());
            case PERCENT -> {
                if (promotion.value().compareTo(BigDecimal.valueOf(100)) > 0) {
                    throw new IllegalArgumentException("Cấu hình mã ưu đãi không hợp lệ");
                }
                yield base.subtotal().multiply(promotion.value()).divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP);
            }
        };
        if (promotion.maxDiscount() != null && promotion.maxDiscount().signum() >= 0) {
            discount = discount.min(promotion.maxDiscount());
        }
        discount = discount.min(base.subtotal().add(base.shippingFee()));
        if (discount.signum() <= 0) {
            throw new IllegalArgumentException("Mã ưu đãi không áp dụng cho phương thức giao hàng này");
        }
        return new OrderQuoteResponse(base.subtotal(), base.shippingFee(), discount,
                base.total().subtract(discount), base.currency());
    }
}
