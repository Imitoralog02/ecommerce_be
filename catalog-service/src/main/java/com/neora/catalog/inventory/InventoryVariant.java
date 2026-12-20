package com.neora.catalog.inventory;

import java.util.Map;

public record InventoryVariant(String id, String productId, String size, String color,
                               int available, Map<String, Integer> reservations) {}
