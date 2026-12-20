package com.neora.customer.wishlist;

import jakarta.validation.constraints.NotBlank;

public record AddWishlistItemRequest(@NotBlank String productId) {}
