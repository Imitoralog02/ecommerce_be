package com.neora.customer.wishlist;

import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;

@Service
public class WishlistService {
    private static final int MAX_ITEMS = 100;
    private final WishlistRepository wishlists;
    private final CatalogClient catalog;

    public WishlistService(WishlistRepository wishlists, CatalogClient catalog) {
        this.wishlists = wishlists;
        this.catalog = catalog;
    }

    public WishlistResponse get(String userId) {
        return enrich(find(userId));
    }

    public WishlistResponse add(String userId, String rawProductId) {
        String productId = rawProductId.trim();
        CatalogProductResponse product = catalog.getProduct(productId);
        WishlistItem item = new WishlistItem(productId, Instant.now());
        return enrich(wishlists.add(userId, item, MAX_ITEMS), product);
    }

    public WishlistResponse remove(String userId, String productId) {
        return enrich(wishlists.remove(userId, productId));
    }

    public void clear(String userId) {
        wishlists.deleteById(userId);
    }

    private Wishlist find(String userId) {
        return wishlists.findById(userId).orElseGet(() -> Wishlist.empty(userId));
    }

    private WishlistResponse enrich(Wishlist wishlist) {
        return enrich(wishlist, null);
    }

    private WishlistResponse enrich(Wishlist wishlist, CatalogProductResponse knownProduct) {
        List<WishlistResponse.Item> items = wishlist.items().stream().map(item -> {
            try {
                CatalogProductResponse product = knownProduct != null && knownProduct.id().equals(item.productId())
                        ? knownProduct : catalog.getProduct(item.productId());
                return new WishlistResponse.Item(item.productId(),item.addedAt(),product,true);
            } catch(com.neora.shared.error.NotFoundException missing) {
                return new WishlistResponse.Item(item.productId(),item.addedAt(),null,false);
            }
        }).toList();
        return new WishlistResponse(items, items.size());
    }
}
