package com.neora.order.ordering;

import com.neora.order.payment.CodPaymentService;
import com.neora.shared.error.NotFoundException;
import com.neora.shared.security.AuthenticatedUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/orders/{id}")
public class OrderHistoryController {
    @org.springframework.beans.factory.annotation.Autowired(required=false) private com.neora.order.payment.OrderPaymentClient online;
    private final OrderRepository orders;
    private final OrderEventRepository events;
    private final CodPaymentService payments;
    public OrderHistoryController(OrderRepository orders,OrderEventRepository events,CodPaymentService payments) {
        this.orders=orders; this.events=events; this.payments=payments;
    }
    private void authorize(AuthenticatedUser user,String id) {
        orders.findById(id).filter(order -> order.status()!=OrderStatus.ABANDONED
                && (order.userId().equals(user.id()) || "ADMIN".equals(user.role())))
                .orElseThrow(() -> new NotFoundException("Không tìm thấy đơn hàng"));
    }
    @GetMapping("/events")
    public List<OrderEventRepository.History> events(@AuthenticationPrincipal AuthenticatedUser user,@PathVariable String id) {
        authorize(user,id); return events.history(id);
    }
    @GetMapping("/payment")
    public Object payment(@AuthenticationPrincipal AuthenticatedUser user,@PathVariable String id) {
        authorize(user,id);
        if(OrderPricing.online(orders.findById(id).orElseThrow().paymentType()))return online.status(id);
        return payments.get(id);
    }
}
