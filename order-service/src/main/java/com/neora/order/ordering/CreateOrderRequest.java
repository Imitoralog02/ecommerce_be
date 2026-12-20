package com.neora.order.ordering;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import jakarta.validation.Valid;

import java.util.List;

public record CreateOrderRequest(
        @NotBlank String shippingType,
        @NotBlank String paymentType,
        @NotBlank String recipientName,
        @NotBlank @Pattern(regexp = "^[0-9+ .()-]{8,20}$") String phone,
        @NotBlank @Size(max = 300) String addressLine,
        @Size(max = 32) String couponCode,
        List<@Valid ExpectedCartItem> expectedCartItems,
        @Size(max=64) String quoteFingerprint,
        @Size(min=1,max=200) List<@NotBlank String> cartItemIds
) {
    public CreateOrderRequest(String shippingType,String paymentType,String recipientName,String phone,String addressLine,
                              String couponCode,List<ExpectedCartItem> expectedCartItems,String quoteFingerprint) {
        this(shippingType,paymentType,recipientName,phone,addressLine,couponCode,expectedCartItems,quoteFingerprint,null);
    }
    public CreateOrderRequest(String shippingType,String paymentType,String recipientName,String phone,String addressLine,
                              String couponCode,List<ExpectedCartItem> expectedCartItems) {
        this(shippingType,paymentType,recipientName,phone,addressLine,couponCode,expectedCartItems,null);
    }
    public record ExpectedCartItem(@NotBlank String id, @Min(1) int quantity, @Min(0) Long revision) {
        public ExpectedCartItem(String id,int quantity) { this(id,quantity,null); }
    }
}
