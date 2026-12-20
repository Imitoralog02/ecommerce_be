package com.neora.order.ordering;

import com.neora.order.promotion.PromotionService;
import com.neora.shared.error.ConflictException;
import com.neora.shared.error.NotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.util.List;

@Service
public class OrderCancellationService {
    private static final Logger log = LoggerFactory.getLogger(OrderCancellationService.class);
    private final OrderRepository orders;
    private final PromotionService promotions;

    @Autowired
    public OrderCancellationService(OrderRepository orders, PromotionService promotions) {
        this.orders = orders;
        this.promotions = promotions;
    }

    public OrderCancellationService(OrderRepository orders) {
        this(orders, null);
    }

    public OrderResponse cancel(String userId, String orderId) {
        Order current = orders.findByIdAndUserId(orderId, userId)
                .orElseThrow(() -> new NotFoundException("Không tìm thấy đơn hàng"));
        if (current.status() == OrderStatus.CANCELLED) return OrderResponse.from(current);
        if (current.status() == null || current.inventoryState() == null
                || !List.of(OrderStatus.PENDING, OrderStatus.CONFIRMED).contains(current.status())
                || !List.of(InventoryState.PENDING, InventoryState.RESERVED).contains(current.inventoryState())) {
            throw new ConflictException("Không thể hủy đơn ở trạng thái hiện tại");
        }
        Order cancelled = orders.cancel(orderId, userId, Instant.now())
                .orElseThrow(() -> new ConflictException("Trạng thái đơn hàng vừa thay đổi; vui lòng thử lại"));
        if (promotions != null && cancelled.couponCode() != null) {
            try {
                promotions.release(cancelled.userId(), cancelled.id(), cancelled.couponCode());
            } catch (RuntimeException failure) {
                log.warn("Chưa thể hoàn lượt voucher cho đơn {}. Worker sẽ thử lại.", cancelled.id(), failure);
            }
        }
        return OrderResponse.from(cancelled);
    }
}
