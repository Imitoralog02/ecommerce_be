package com.neora.cart.basket;

import com.neora.shared.error.NotFoundException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class CartService {
    private final CartRepository carts;
    private final RestClient catalog;

    public CartService(CartRepository carts, RestClient.Builder builder,
                       @Value("${services.catalog-url:http://localhost:8082}") String catalogUrl) {
        this.carts = carts;
        this.catalog = builder.baseUrl(catalogUrl).build();
    }

    public CartResponse get(String userId) { return enrich(carts.findByUserId(userId)); }

    public CartResponse add(String userId, AddItemRequest request) {
        CartResponse.Product product = product(request.productId());
        if (!product.availableSizes().contains(request.selectedSize())) throw new IllegalArgumentException("Kích cỡ không hợp lệ");
        if (!product.colorNames().contains(request.selectedColor())) throw new IllegalArgumentException("Màu sắc không hợp lệ");
        return enrich(carts.mutate(userId, cart -> {
            List<CartItem> items = new ArrayList<>(cart.items());
            int index = -1;
            for (int i = 0; i < items.size(); i++) {
                CartItem item = items.get(i);
                if (item.productId().equals(request.productId()) && item.selectedSize().equals(request.selectedSize())
                        && item.selectedColor().equals(request.selectedColor())) index = i;
            }
            if (index >= 0) {
                CartItem current = items.get(index);
                items.set(index, current.withQuantity(Math.min(99, current.quantity() + request.quantity())));
            } else {
                items.add(new CartItem(UUID.randomUUID().toString(), request.productId(), request.selectedSize(),
                        request.selectedColor(), request.quantity()));
            }
            return new Cart(userId, items);
        }));
    }

    public CartResponse update(String userId, String itemId, int quantity) {
        return enrich(carts.mutate(userId, cart -> {
            List<CartItem> items = new ArrayList<>(cart.items());
            int index = indexOf(items, itemId);
            items.set(index, items.get(index).withQuantity(quantity));
            return new Cart(userId, items);
        }));
    }

    public CartResponse remove(String userId, String itemId) {
        return enrich(carts.mutate(userId, cart -> {
            List<CartItem> items = new ArrayList<>(cart.items());
            items.remove(indexOf(items, itemId));
            return new Cart(userId, items);
        }));
    }

    public void clear(String userId) { carts.mutate(userId, current -> Cart.empty(userId)); }

    public void consumeItems(String userId, List<String> itemIds) {
        if (itemIds == null || itemIds.isEmpty()) return;
        consumeSnapshot(userId,itemIds.stream().map(id -> new PurchasedItem(id,0)).toList());
    }

    public void consumeSnapshot(String userId,List<PurchasedItem> items) {
        if(items==null || items.isEmpty()) return;
        carts.mutate(userId, current -> new Cart(userId, current.items().stream()
                .filter(item -> items.stream().noneMatch(bought -> bought.id().equals(item.id()) && bought.revision()==item.revision())).toList()));
    }

    public record PurchasedItem(String id,long revision) {}

    private CartResponse enrich(Cart cart) {
        List<CartResponse.Item> items = cart.items().stream().map(item -> {
            CartResponse.Product product;
            boolean available=true;
            try { product=product(item.productId()); }
            catch(RestClientResponseException missing) {
                if(missing.getStatusCode().value()!=404) throw missing;
                available=false;
                product=new CartResponse.Product(item.productId(),"Sản phẩm đã ngừng bán",BigDecimal.ZERO,
                        List.of(),List.of(),"",null);
            }
            return new CartResponse.Item(item.id(), product, item.selectedSize(), item.selectedColor(), item.quantity(),
                    product.price().multiply(BigDecimal.valueOf(item.quantity())),item.revision(),available);
        }).toList();
        BigDecimal subtotal = items.stream().map(CartResponse.Item::totalPrice).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new CartResponse(items, items.stream().mapToInt(CartResponse.Item::quantity).sum(), subtotal,
                BigDecimal.ZERO, BigDecimal.ZERO, subtotal);
    }

    private CartResponse.Product product(String id) {
        CartResponse.Product product = catalog.get().uri("/api/v1/products/{id}", id).retrieve()
                .body(CartResponse.Product.class);
        if (product == null) throw new NotFoundException("Không tìm thấy sản phẩm");
        return product;
    }

    private int indexOf(List<CartItem> items, String id) {
        for (int i = 0; i < items.size(); i++) if (items.get(i).id().equals(id)) return i;
        throw new NotFoundException("Không tìm thấy sản phẩm trong giỏ");
    }
}
