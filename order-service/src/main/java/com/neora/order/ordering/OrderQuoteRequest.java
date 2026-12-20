package com.neora.order.ordering;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record OrderQuoteRequest(@NotBlank String shippingType, @Size(max = 32) String couponCode,
                                @Size(min=1,max=200) java.util.List<@NotBlank String> cartItemIds) {
    public OrderQuoteRequest(String shippingType,String couponCode) { this(shippingType,couponCode,null); }
}
