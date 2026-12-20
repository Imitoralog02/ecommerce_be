package com.neora.customer.wishlist;

import java.util.List;

public record Wishlist(String userId, List<WishlistItem> items) {
    public static Wishlist empty(String userId) {
        return new Wishlist(userId, List.of());
    }
}
