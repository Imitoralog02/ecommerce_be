package com.neora.customer.address;

import java.time.Instant;

public record ShippingAddress(
        String id,
        String userId,
        String recipientName,
        String phoneNumber,
        String streetAddress,
        String ward,
        String district,
        String city,
        boolean isDefault,
        String label,
        Instant createdAt,
        Instant updatedAt
) {
    public ShippingAddress withDetails(String name, String phone, String street, String newWard,
                                       String newDistrict, String newCity, boolean defaultAddress,
                                       String newLabel) {
        return new ShippingAddress(id, userId, name, phone, street, newWard, newDistrict, newCity,
                defaultAddress, newLabel, createdAt, Instant.now());
    }

    public ShippingAddress withDefault(boolean defaultAddress) {
        return new ShippingAddress(id, userId, recipientName, phoneNumber, streetAddress, ward, district, city,
                defaultAddress, label, createdAt, Instant.now());
    }
}
