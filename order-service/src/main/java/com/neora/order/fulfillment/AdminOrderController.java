package com.neora.order.fulfillment;

import com.neora.order.ordering.OrderResponse;
import com.neora.order.ordering.Order;
import com.neora.order.ordering.OrderStatus;
import com.neora.order.ordering.OrderRepository;
import com.neora.shared.security.AuthenticatedUser;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/admin/orders")
public class AdminOrderController {
    private final OrderRepository orders;

    public AdminOrderController(OrderRepository orders) {
        this.orders = orders;
    }

    public PageResponse list(AuthenticatedUser user,int page,int size,String keyword,OrderStatus status) {
        return list(user,page,size,keyword,status,null,null,null,null);
    }

    public PageResponse list(AuthenticatedUser user,int page,int size,String keyword,OrderStatus status,String customerId,
            String paymentType,java.time.LocalDate from,java.time.LocalDate to) {
        return list(user,page,size,keyword,status,customerId,paymentType,from,to,com.neora.shared.admin.ReportDataScope.BUSINESS);
    }

    @GetMapping
    public PageResponse list(@AuthenticationPrincipal AuthenticatedUser user,
                             @RequestParam(defaultValue = "0") int page,
                             @RequestParam(defaultValue = "20") int size,
                             @RequestParam(required = false) String keyword,
                             @RequestParam(required = false) OrderStatus status,
                             @RequestParam(required = false) String customerId,
                             @RequestParam(required = false) String paymentType,
                             @RequestParam(required = false) java.time.LocalDate from,
                             @RequestParam(required = false) java.time.LocalDate to,
                             @RequestParam(defaultValue="BUSINESS") com.neora.shared.admin.ReportDataScope dataScope) {
        requireAdmin(user);
        int safePage = Math.max(0, page);
        int safeSize = Math.min(100, Math.max(1, size));
        var search = orders.searchVisible(safePage, safeSize, keyword, status, customerId, paymentType, from, to, dataScope);
        long total = search.summary().total();
        List<AdminOrder> content = search.content().stream().map(AdminOrder::from).toList();
        return new PageResponse(content, safePage, safeSize, total,
                total == 0 ? 0 : (int) Math.ceil((double) total / safeSize), search.summary(), "ALL", dataScope.name());
    }

    @GetMapping("/{id}")
    public AdminOrder get(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable String id) {
        requireAdmin(user);
        Order order = orders.findById(id).filter(value -> value.status() != OrderStatus.ABANDONED)
                .orElseThrow(() -> new com.neora.shared.error.NotFoundException("Không tìm thấy đơn hàng"));
        return AdminOrder.from(order);
    }

    private static void requireAdmin(AuthenticatedUser user) {
        if (user == null || !"ADMIN".equals(user.role())) {
            throw new AccessDeniedException("Chỉ quản trị viên được xem đơn hàng");
        }
    }

    public record AdminOrder(String userId, OrderResponse order) {
        static AdminOrder from(Order order) { return new AdminOrder(order.userId(), OrderResponse.from(order)); }
    }

    public record PageResponse(List<AdminOrder> content, int page, int size, long totalElements, int totalPages,
                               OrderRepository.VisibleSummary summary, String searchScope, String dataScope) {}
}
