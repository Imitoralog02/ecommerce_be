package com.neora.order.service;

import com.neora.order.dto.CreateOrderRequest;
import com.neora.order.dto.AbandonOrderResponse;
import com.neora.order.dto.OrderResponse;
import com.neora.order.dto.OrderQuoteRequest;
import com.neora.order.dto.OrderQuoteResponse;
import com.neora.order.model.Order;
import com.neora.order.model.OrderItem;
import com.neora.order.model.OrderStatus;
import com.neora.order.model.InventoryState;
import com.neora.order.repository.OrderRepository;
import com.neora.order.promotion.PromotionService;
import com.neora.shared.error.NotFoundException;
import com.neora.shared.error.ConflictException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

@Service
public class OrderService {
    private final OrderRepository orders;
    private final RestClient cart;
    private final PromotionService promotions;

    @Autowired
    public OrderService(OrderRepository orders, RestClient.Builder builder,
                        @Value("${services.cart-url:http://localhost:8083}") String cartUrl,
                        PromotionService promotions) {
        this.orders = orders;
        this.cart = builder.baseUrl(cartUrl).build();
        this.promotions = promotions;
    }

    public OrderService(OrderRepository orders, RestClient.Builder builder, String cartUrl) {
        this(orders, builder, cartUrl, null);
    }

    public OrderQuoteResponse quote(String userId, String token, OrderQuoteRequest request) {
        return quote(userId, subtotal(loadCart(token)), request.shippingType(), request.couponCode());
    }

    public OrderResponse create(String userId, String token, String idempotencyKey, CreateOrderRequest request) {
        String orderId = OrderIdempotency.orderId(userId, idempotencyKey);
        String fingerprint = OrderIdempotency.fingerprint(request);
        Order existing = orders.findById(orderId).orElse(null);
        if (existing != null) return repeatedRequest(existing, userId, fingerprint);

        CartResponse cartResponse = loadCart(token);
        verifyExpectedCart(request, cartResponse);
        OrderQuoteResponse quote = quote(userId, subtotal(cartResponse), request.shippingType(), request.couponCode());
        boolean claimed = promotions != null && promotions.claim(userId, orderId, request.couponCode());
        List<OrderItem> items = cartResponse.items().stream().map(item -> new OrderItem(item.id(), item.product().id(),
                item.product().title(), item.product().imagePath(), item.selectedSize(), item.selectedColor(),
                item.quantity(), item.product().price(), item.totalPrice(), item.product().flashSaleId())).toList();
        Instant now = Instant.now();
        Order order;
        try {
            order = orders.insert(new Order(orderId, userId, OrderStatus.PENDING, InventoryState.PENDING,
                    items, quote.subtotal(),
                    quote.shippingFee(), quote.discount(), quote.total(),
                    OrderPricing.shippingType(request.shippingType()), OrderPricing.paymentType(request.paymentType()),
                    request.recipientName().trim(), request.phone().trim(), request.addressLine().trim(),
                    fingerprint, null, null, null, null, null, null, null, now, now,
                    request.couponCode() == null || request.couponCode().isBlank() ? null :
                            request.couponCode().trim().toUpperCase(java.util.Locale.ROOT)));
        } catch (DuplicateKeyException duplicate) {
            Order saved = orders.findById(orderId).orElse(null);
            if (saved == null) {
                if (claimed) promotions.release(userId, orderId, request.couponCode());
                throw new ConflictException("Giỏ hàng đã được dùng cho một đơn khác; vui lòng tải lại giỏ hàng");
            }
            return repeatedRequest(saved, userId, fingerprint);
        } catch (RuntimeException failure) {
            if (claimed && orders.findById(orderId).isEmpty()) {
                promotions.release(userId, orderId, request.couponCode());
            }
            throw failure;
        }
        return OrderResponse.from(order);
    }

    public List<OrderResponse> list(String userId) {
        return orders.findByUserIdOrderByCreatedAtDesc(userId).stream()
                .filter(order -> order.status() != OrderStatus.ABANDONED)
                .map(OrderResponse::from).toList();
    }

    public OrderResponse get(String userId, String id) {
        return OrderResponse.from(orders.findByIdAndUserId(id, userId)
                .filter(order -> order.status() != OrderStatus.ABANDONED)
                .orElseThrow(() -> new NotFoundException("Không tìm thấy đơn hàng")));
    }

    public OrderResponse getByIdempotencyKey(String userId, String idempotencyKey) {
        return get(userId, OrderIdempotency.orderId(userId, idempotencyKey));
    }

    public AbandonOrderResponse abandon(String userId, String idempotencyKey) {
        String id = OrderIdempotency.orderId(userId, idempotencyKey);
        Order existing = orders.findById(id).orElse(null);
        if (existing != null) return abandonOutcome(existing, userId);

        Instant now = Instant.now();
        Order marker = new Order(id, userId, OrderStatus.ABANDONED, InventoryState.REJECTED,
                List.of(), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                "", "", "", "", "", null, null, null, null, null, now, now);
        try {
            orders.insert(marker);
            return AbandonOrderResponse.abandoned();
        } catch (DuplicateKeyException duplicate) {
            return abandonOutcome(orders.findById(id).orElseThrow(() -> duplicate), userId);
        }
    }

    private AbandonOrderResponse abandonOutcome(Order existing, String userId) {
        if (!existing.userId().equals(userId)) throw new NotFoundException("Không tìm thấy đơn hàng");
        if (existing.status() == OrderStatus.ABANDONED) return AbandonOrderResponse.abandoned();
        return AbandonOrderResponse.found(OrderResponse.from(existing));
    }

    private OrderResponse repeatedRequest(Order existing, String userId, String fingerprint) {
        if (existing.status() == OrderStatus.ABANDONED) {
            throw new ConflictException("Yêu cầu đặt hàng này đã được kết thúc; vui lòng dùng key mới");
        }
        if (!existing.userId().equals(userId) || !fingerprint.equals(existing.requestFingerprint())) {
            throw new ConflictException("Idempotency-Key đã được sử dụng cho một yêu cầu khác");
        }
        return OrderResponse.from(existing);
    }

    private CartResponse loadCart(String token) {
        CartResponse response = cart.get().uri("/api/v1/cart")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token).retrieve().body(CartResponse.class);
        if (response == null || response.items() == null || response.items().isEmpty()) {
            throw new IllegalArgumentException("Giỏ hàng đang trống");
        }
        return response;
    }

    private void verifyExpectedCart(CreateOrderRequest request, CartResponse snapshot) {
        if (request.expectedCartItems() == null) return;
        List<String> expected = request.expectedCartItems().stream()
                .map(item -> item.id() + ":" + item.quantity()).sorted().toList();
        List<String> actual = snapshot.items().stream()
                .map(item -> item.id() + ":" + item.quantity()).sorted().toList();
        if (!expected.equals(actual)) {
            throw new ConflictException("Giỏ hàng đã thay đổi. Vui lòng kiểm tra lại trước khi đặt hàng");
        }
    }

    private BigDecimal subtotal(CartResponse snapshot) {
        return snapshot.items().stream().map(item -> {
            if (item.product() == null || item.product().price() == null ||
                    item.product().price().signum() < 0 || item.quantity() < 1) {
                throw new IllegalArgumentException("Giỏ hàng chứa sản phẩm không hợp lệ");
            }
            return item.product().price().multiply(BigDecimal.valueOf(item.quantity()));
        }).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private OrderQuoteResponse quote(String userId, BigDecimal subtotal, String shippingType, String couponCode) {
        return promotions == null ? OrderPricing.quote(subtotal, shippingType, couponCode)
                : promotions.quote(userId, subtotal, shippingType, couponCode);
    }

    private record Product(String id, String title, BigDecimal price, String imagePath, String flashSaleId) {}
    private record CartItem(String id, Product product, String selectedSize, String selectedColor,
                            int quantity, BigDecimal totalPrice) {}
    private record CartResponse(List<CartItem> items, BigDecimal subtotal, BigDecimal discount) {}
}
