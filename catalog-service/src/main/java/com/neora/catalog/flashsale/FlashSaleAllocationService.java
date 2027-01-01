package com.neora.catalog.flashsale;

import org.springframework.stereotype.Service;

@Service
public class FlashSaleAllocationService {
    private static final int LEGACY_QUOTA = 20;
    private final FlashSaleAllocationRepository allocations;

    public FlashSaleAllocationService(FlashSaleAllocationRepository allocations) {
        this.allocations = allocations;
    }

    public FlashSaleAllocation allocation(FlashSale campaign, FlashSale.Offer offer) {
        int quota = offer.quota() == null ? LEGACY_QUOTA : offer.quota();
        if (quota < 1 || quota > 1_000_000) throw new IllegalArgumentException("Hạn mức Flash Sale không hợp lệ");
        return allocations.createIfAbsent(id(campaign.id(), offer.productId()), campaign.id(), offer.productId(), quota);
    }

    private static String id(String campaignId,String productId){return campaignId+":"+productId;}
}
