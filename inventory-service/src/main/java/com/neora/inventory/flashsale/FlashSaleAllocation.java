package com.neora.inventory.flashsale;

import java.util.Map;

public record FlashSaleAllocation(String id, String campaignId, String productId,
                                  int capacity, int available, Map<String, Integer> reservations) {}
