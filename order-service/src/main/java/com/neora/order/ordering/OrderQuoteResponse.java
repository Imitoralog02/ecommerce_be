package com.neora.order.ordering;

import java.math.BigDecimal;

public record OrderQuoteResponse(
        BigDecimal subtotal,
        BigDecimal shippingFee,
        BigDecimal discount,
        BigDecimal total,
        String currency,
        String quoteFingerprint
) {
    public OrderQuoteResponse(BigDecimal subtotal,BigDecimal shippingFee,BigDecimal discount,BigDecimal total,String currency) {
        this(subtotal,shippingFee,discount,total,currency,null);
    }
    public OrderQuoteResponse withFingerprint(String fingerprint) {
        return new OrderQuoteResponse(subtotal,shippingFee,discount,total,currency,fingerprint);
    }
}
