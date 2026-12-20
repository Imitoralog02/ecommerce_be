package com.neora.customer.wishlist;

import java.time.Instant;

public record WishlistItem(String productId, Instant addedAt) {}
