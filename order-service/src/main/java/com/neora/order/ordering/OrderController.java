package com.neora.order.ordering;

import com.neora.order.fulfillment.OrderFulfillmentService;
import com.neora.shared.security.AuthenticatedUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/orders")
public class OrderController {
    private final OrderService orders;
    private final OrderCancellationService cancellations;
    private final OrderFulfillmentService fulfillment;
    public OrderController(OrderService orders, OrderCancellationService cancellations,
                           OrderFulfillmentService fulfillment) {
        this.orders = orders;
        this.cancellations = cancellations;
        this.fulfillment = fulfillment;
    }
    @PostMapping("/quote")
    public OrderQuoteResponse quote(@AuthenticationPrincipal AuthenticatedUser user, Authentication authentication,
                                    @Valid @RequestBody OrderQuoteRequest request) {
        return orders.quote(user.id(), authentication.getCredentials().toString(), request);
    }
    @PostMapping @ResponseStatus(HttpStatus.CREATED)
    public OrderResponse create(@AuthenticationPrincipal AuthenticatedUser user, Authentication authentication,
                                @RequestHeader("Idempotency-Key") String idempotencyKey,
                                @Valid @RequestBody CreateOrderRequest request) {
        return orders.create(user.id(), authentication.getCredentials().toString(), idempotencyKey, request);
    }
    @GetMapping public List<OrderResponse> list(@AuthenticationPrincipal AuthenticatedUser user) {
        return orders.list(user.id());
    }
    @GetMapping("/by-request/{idempotencyKey}")
    public OrderResponse getByRequest(@AuthenticationPrincipal AuthenticatedUser user,
                                      @PathVariable String idempotencyKey) {
        return orders.getByIdempotencyKey(user.id(), idempotencyKey);
    }
    @PostMapping("/by-request/{idempotencyKey}/abandon")
    public AbandonOrderResponse abandon(@AuthenticationPrincipal AuthenticatedUser user,
                                        @PathVariable String idempotencyKey) {
        return orders.abandon(user.id(), idempotencyKey);
    }
    @GetMapping("/{id}") public OrderResponse get(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable String id) {
        return orders.get(user.id(), id);
    }
    @PatchMapping("/{id}/cancel")
    public OrderResponse cancel(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable String id) {
        return cancellations.cancel(user.id(), id);
    }

    @PatchMapping("/{id}/fulfillment")
    public OrderResponse advance(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable String id,
                                 @Valid @RequestBody FulfillmentRequest request) {
        if (!"ADMIN".equals(user.role())) throw new AccessDeniedException("Chỉ quản trị viên được cập nhật giao hàng");
        return fulfillment.advance(id, request.status(), request.trackingNumber(), request.estimatedDelivery(),user.id(),
                request.codCollection()==null ? null:request.codCollection().amount(),
                request.codCollection()==null ? null:request.codCollection().reference());
    }

    public record FulfillmentRequest(@NotNull OrderStatus status, @Size(max = 100) String trackingNumber,
                                     @Size(max = 10) String estimatedDelivery,@Valid CodCollection codCollection) {
        public FulfillmentRequest(OrderStatus status,String trackingNumber,String estimatedDelivery) {
            this(status,trackingNumber,estimatedDelivery,null);
        }
    }
    public record CodCollection(@NotNull @jakarta.validation.constraints.DecimalMin("0") java.math.BigDecimal amount,
                                @jakarta.validation.constraints.NotBlank @Size(max=100) String reference) {}
}
