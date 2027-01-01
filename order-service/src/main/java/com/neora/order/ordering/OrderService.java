package com.neora.order.ordering;

import com.neora.order.promotion.PromotionService;
import com.neora.shared.error.NotFoundException;
import com.neora.shared.error.ConflictException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.client.RestClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

@Service
public class OrderService {
    @Autowired(required=false) private com.neora.order.payment.OrderPaymentClient paymentClient;
    private final OrderRepository orders;
    private final RestClient cart;
    private final PromotionService promotions;
    private final TransactionTemplate transactions;

    @Autowired
    public OrderService(OrderRepository orders, RestClient.Builder builder,
                        @Value("${services.cart-url:http://localhost:8083}") String cartUrl,
                        PromotionService promotions, PlatformTransactionManager manager) {
        this.orders = orders;
        this.cart = builder.baseUrl(cartUrl).build();
        this.promotions = promotions;
        this.transactions=manager==null ? null:new TransactionTemplate(manager);
    }

    public OrderService(OrderRepository orders,RestClient.Builder builder,String cartUrl,PromotionService promotions) {
        this(orders,builder,cartUrl,promotions,null);
    }

    public OrderService(OrderRepository orders, RestClient.Builder builder, String cartUrl) {
        this(orders, builder, cartUrl, null);
    }

    public OrderQuoteResponse quote(String userId, String token, OrderQuoteRequest request) {
        CartResponse snapshot=selectedCart(loadCart(token),request.cartItemIds());
        var quote=quote(userId,subtotal(snapshot),request.shippingType(),request.couponCode());
        return quote.withFingerprint(quoteFingerprint(snapshot,quote,request.shippingType(),request.couponCode()));
    }

    public OrderResponse create(String userId, String token, String idempotencyKey, CreateOrderRequest request) {
        String orderId = OrderIdempotency.orderId(userId, idempotencyKey);
        String fingerprint = OrderIdempotency.fingerprint(request);
        Order existing = orders.findById(orderId).orElse(null);
        if (existing != null) return repeatedRequest(existing, userId, fingerprint);

        if(OrderPricing.online(OrderPricing.paymentType(request.paymentType()))) {
            if(paymentClient==null)throw new IllegalStateException("Payment service is required for online checkout");
            paymentClient.requireMethod(OrderPricing.paymentType(request.paymentType()));
        }
        CartResponse cartResponse = selectedCart(loadCart(token),request.cartItemIds());
        return createPrepared(userId, idempotencyKey, request, cartResponse);
    }

    private OrderResponse createPrepared(String userId,String idempotencyKey,CreateOrderRequest request,CartResponse cartResponse) {
        String orderId=OrderIdempotency.orderId(userId,idempotencyKey);
        String fingerprint=OrderIdempotency.fingerprint(request);
        Order existing=orders.findById(orderId).orElse(null);
        if(existing!=null)return repeatedRequest(existing,userId,fingerprint);
        verifyExpectedCart(request, cartResponse);
        // HTTP happens before the local transaction. Promotion locking, revalidation,
        // order/items and the claim then commit or roll back together.
        try {
            Order saved=transactions==null ? persist(userId,orderId,fingerprint,request,cartResponse)
                    : transactions.execute(status -> persist(userId,orderId,fingerprint,request,cartResponse));
            return OrderResponse.from(saved);
        } catch(DuplicateKeyException duplicate) {
            Order saved=orders.findById(orderId).orElse(null);
            if(saved!=null) return repeatedRequest(saved,userId,fingerprint);
            throw new ConflictException("Giỏ hàng đã được dùng cho một đơn khác; vui lòng tải lại giỏ hàng");
        }
    }

    private Order persist(String userId,String orderId,String fingerprint,CreateOrderRequest request,CartResponse cartResponse) {
        orders.lockRequest(orderId);
        Order repeated=orders.findById(orderId).orElse(null);
        if(repeated!=null) return validateRepeated(repeated,userId,fingerprint);
        OrderQuoteResponse quote=promotions==null ? OrderPricing.quote(subtotal(cartResponse),request.shippingType(),request.couponCode())
                : transactions==null ? quote(userId,subtotal(cartResponse),request.shippingType(),request.couponCode())
                : promotions.quoteForCheckout(userId,subtotal(cartResponse),request.shippingType(),request.couponCode());
        if(request.quoteFingerprint()!=null && !request.quoteFingerprint().equals(
                quoteFingerprint(cartResponse,quote,request.shippingType(),request.couponCode())))
            throw new ConflictException("Báo giá đã thay đổi; vui lòng tải lại và xác nhận trước khi đặt hàng");
        List<OrderItem> items = cartResponse.items().stream().map(item -> new OrderItem(cartResponse.manualActor()!=null ? null : item.id(), item.product().id(),
                item.product().title(), item.product().imagePath(), item.selectedSize(), item.selectedColor(),
                item.quantity(), item.product().price(),item.product().price().multiply(BigDecimal.valueOf(item.quantity())),
                item.product().flashSaleId(),item.revision())).toList();
        Instant now = Instant.now();
        Order order;
        Order prepared = new Order(
            orderId,
            userId,
            OrderStatus.PENDING,
            InventoryState.PENDING,
            items,
            quote.subtotal(),
            quote.shippingFee(),
            quote.discount(),
            quote.total(),
            OrderPricing.shippingType(request.shippingType()),
            OrderPricing.paymentType(request.paymentType()),
            request.recipientName().trim(),
            request.phone().trim(),
            request.addressLine().trim(),
            fingerprint,
            null,
            cartResponse.manualActor()!=null ? now : null,
            null,
            null,
            now,
            now,
            request.couponCode() == null || request.couponCode().isBlank() ? null :
                            request.couponCode().trim().toUpperCase(java.util.Locale.ROOT)
        );
        order = cartResponse.manualActor()==null ? orders.insert(prepared) : orders.insert(prepared,cartResponse.manualActor());
        if(promotions!=null) promotions.claim(userId,orderId,request.couponCode());
        return order;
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
        Order marker = new Order(
            id,
            userId,
            OrderStatus.ABANDONED,
            InventoryState.REJECTED,
            List.of(),
            BigDecimal.ZERO,
            BigDecimal.ZERO,
            BigDecimal.ZERO,
            BigDecimal.ZERO,
            "",
            "",
            "",
            "",
            "",
            null,
            null,
            null,
            now,
            now
        );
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
        return OrderResponse.from(validateRepeated(existing,userId,fingerprint));
    }

    private Order validateRepeated(Order existing,String userId,String fingerprint) {
        if (existing.status() == OrderStatus.ABANDONED) {
            throw new ConflictException("Yêu cầu đặt hàng này đã được kết thúc; vui lòng dùng key mới");
        }
        if (!existing.userId().equals(userId) || !fingerprint.equals(existing.requestFingerprint())) {
            throw new ConflictException("Idempotency-Key đã được sử dụng cho một yêu cầu khác");
        }
        return existing;
    }

    private CartResponse loadCart(String token) {
        RemoteCart response = cart.get().uri("/api/v1/cart")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token).retrieve().body(RemoteCart.class);
        if (response == null || response.items() == null || response.items().isEmpty()) {
            throw new IllegalArgumentException("Giỏ hàng đang trống");
        }
        return new CartResponse(response.items(),response.subtotal(),response.discount());
    }

    private CartResponse selectedCart(CartResponse snapshot,List<String> ids) {
        if(ids==null) return snapshot; // Backward compatibility for earlier clients.
        if(ids.isEmpty() || ids.size()>200 || ids.stream().anyMatch(id -> id==null || id.isBlank())
                || new java.util.HashSet<>(ids).size()!=ids.size())
            throw new IllegalArgumentException("Vui lòng chọn sản phẩm hợp lệ để thanh toán");
        var selected=java.util.Set.copyOf(ids);
        var items=snapshot.items().stream().filter(item -> selected.contains(item.id())).toList();
        if(items.size()!=selected.size()) throw new ConflictException("Sản phẩm đã chọn đã thay đổi; vui lòng tải lại giỏ hàng");
        return new CartResponse(items,BigDecimal.ZERO,BigDecimal.ZERO);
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
        for(var expectedItem:request.expectedCartItems()) if(expectedItem.revision()!=null && snapshot.items().stream()
                .noneMatch(item -> item.id().equals(expectedItem.id()) && item.revision().longValue()==expectedItem.revision().longValue()))
            throw new ConflictException("Phiên bản giỏ đã thay đổi; vui lòng xác nhận lại");
    }

    private BigDecimal subtotal(CartResponse snapshot) {
        return snapshot.items().stream().map(item -> {
            if (Boolean.FALSE.equals(item.available()) || item.product() == null || item.product().price() == null ||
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
                            int quantity, BigDecimal totalPrice,Long revision,Boolean available) {
        private CartItem { revision=revision==null ? 0L:revision; }
    }
    private record CartResponse(List<CartItem> items, BigDecimal subtotal, BigDecimal discount,String manualActor) {
        private CartResponse(List<CartItem> items,BigDecimal subtotal,BigDecimal discount){this(items,subtotal,discount,null);}
    }

    private record RemoteCart(List<CartItem> items, BigDecimal subtotal, BigDecimal discount) {}

    /** Catalog-priced input, never an administrator-supplied unit price or customer cart. */
    public record ManualLine(String productId,String title,String imagePath,String size,String color,
                             int quantity,BigDecimal unitPrice,String flashSaleId) {}

    private CartResponse manualSnapshot(List<ManualLine> lines,String actor) {
        var items=new java.util.ArrayList<CartItem>();
        for(int i=0;i<lines.size();i++) {
            var line=lines.get(i);
            items.add(new CartItem("manual-line-"+i,new Product(line.productId(),line.title(),line.unitPrice(),line.imagePath(),line.flashSaleId()),
                    line.size(),line.color(),line.quantity(),line.unitPrice().multiply(BigDecimal.valueOf(line.quantity())),0L,true));
        }
        return new CartResponse(items,BigDecimal.ZERO,BigDecimal.ZERO,actor);
    }

    public OrderQuoteResponse quoteManual(String userId,List<ManualLine> lines,String shipping,String coupon) {
        var snapshot=manualSnapshot(lines,null);
        var quote=quote(userId,subtotal(snapshot),shipping,coupon);
        return quote.withFingerprint(quoteFingerprint(snapshot,quote,shipping,coupon));
    }

    public OrderResponse createManual(String actor,String userId,String requestKey,CreateOrderRequest request,List<ManualLine> lines) {
        return createPrepared(userId,requestKey,request,manualSnapshot(lines,actor));
    }

    private String quoteFingerprint(CartResponse cart,OrderQuoteResponse quote,String shipping,String coupon) {
        StringBuilder text=new StringBuilder();
        var sorted=cart.items().stream().sorted(java.util.Comparator.comparing(CartItem::id)).toList();
        for(var item:sorted) for(String value:List.of(item.id(),Long.toString(item.revision()),item.product().id(),
                item.selectedSize()==null ? "":item.selectedSize(),item.selectedColor()==null ? "":item.selectedColor(),
                Integer.toString(item.quantity()),item.product().price().stripTrailingZeros().toPlainString(),
                item.product().flashSaleId()==null ? "":item.product().flashSaleId())) text.append(value.length()).append(':').append(value);
        for(String value:List.of(OrderPricing.shippingType(shipping),coupon==null ? "":coupon.trim().toUpperCase(java.util.Locale.ROOT),
                quote.subtotal().stripTrailingZeros().toPlainString(),quote.shippingFee().stripTrailingZeros().toPlainString(),
                quote.discount().stripTrailingZeros().toPlainString(),quote.total().stripTrailingZeros().toPlainString(),quote.currency()))
            text.append(value.length()).append(':').append(value);
        return OrderIdempotency.digest(text.toString());
    }
}
