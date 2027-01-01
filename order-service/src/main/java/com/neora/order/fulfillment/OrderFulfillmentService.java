package com.neora.order.fulfillment;

import com.neora.order.ordering.OrderResponse;
import com.neora.order.ordering.InventoryState;
import com.neora.order.ordering.Order;
import com.neora.order.ordering.OrderStatus;
import com.neora.order.ordering.OrderRepository;
import com.neora.shared.error.ConflictException;
import com.neora.shared.error.NotFoundException;
import org.springframework.stereotype.Service;
import com.neora.order.payment.CodPaymentService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;

import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;

@Service
public class OrderFulfillmentService {
    private final OrderRepository orders;
    private final CodPaymentService payments;

    public OrderFulfillmentService(OrderRepository orders) {
        this(orders,null);
    }
    @Autowired
    public OrderFulfillmentService(OrderRepository orders,CodPaymentService payments) { this.orders=orders; this.payments=payments; }

    @Transactional
    public OrderResponse advance(String orderId, OrderStatus next, String trackingNumber, String estimatedDelivery) {
        return advance(orderId,next,trackingNumber,estimatedDelivery,"admin",null,null);
    }
    @Transactional
    public OrderResponse advance(String orderId,OrderStatus next,String trackingNumber,String estimatedDelivery,
                                 String actor,BigDecimal collectedAmount,String collectionReference) {
        Order current = (payments==null ? orders.findById(orderId):orders.lock(orderId))
                .orElseThrow(() -> new NotFoundException("Không tìm thấy đơn hàng"));
        OrderStatus previous = switch (next) {
            case PROCESSING -> OrderStatus.CONFIRMED;
            case SHIPPED -> OrderStatus.PROCESSING;
            case DELIVERED -> OrderStatus.SHIPPED;
            default -> throw new IllegalArgumentException("Trạng thái giao hàng không hợp lệ");
        };
        if (current.status() == next) {
            if(next==OrderStatus.DELIVERED && payments!=null && !com.neora.order.ordering.OrderPricing.online(current.paymentType())) payments.collect(orderId,collectedAmount,collectionReference,actor);
            return OrderResponse.from(current);
        }
        if (current.status() != previous || current.inventoryState() != InventoryState.RESERVED) {
            throw new ConflictException("Không thể chuyển trạng thái đơn hàng tại thời điểm này");
        }
        if (next == OrderStatus.SHIPPED && (trackingNumber == null || trackingNumber.isBlank())) {
            throw new IllegalArgumentException("Cần mã vận đơn khi bắt đầu giao hàng");
        }
        if (estimatedDelivery != null && !estimatedDelivery.isBlank()) {
            try {
                LocalDate.parse(estimatedDelivery);
            } catch (DateTimeParseException invalid) {
                throw new IllegalArgumentException("Ngày dự kiến giao phải theo định dạng YYYY-MM-DD", invalid);
            }
        }
        Instant now = Instant.now();
        if(next==OrderStatus.DELIVERED && !com.neora.order.ordering.OrderPricing.online(current.paymentType())) {
            if(payments==null) throw new IllegalArgumentException("Cần xác nhận thu COD");
            payments.collect(orderId,collectedAmount,collectionReference,actor);
        }
        orders.actor("ADMIN",actor,"FULFILLMENT_ADVANCED");
        Order changed = orders.advance(orderId, previous, next,
                        trackingNumber == null || trackingNumber.isBlank() ? null : trackingNumber.trim(),
                        estimatedDelivery == null || estimatedDelivery.isBlank() ? null : estimatedDelivery, now)
                .orElseThrow(() -> new ConflictException("Trạng thái đơn hàng vừa thay đổi; vui lòng thử lại"));
        return OrderResponse.from(changed);
    }
}
