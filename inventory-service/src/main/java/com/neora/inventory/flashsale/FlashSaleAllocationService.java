package com.neora.inventory.flashsale;

import com.neora.shared.error.ConflictException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class FlashSaleAllocationService {
    private static final int LEGACY_QUOTA = 20;
    private final FlashSaleAllocationRepository allocations;
    private final FlashSaleRepository campaigns;

    public FlashSaleAllocationService(FlashSaleAllocationRepository allocations, FlashSaleRepository campaigns) {
        this.allocations = allocations;
        this.campaigns = campaigns;
    }

    public FlashSaleAllocation allocation(FlashSale campaign, FlashSale.Offer offer) {
        int quota = offer.quota() == null ? LEGACY_QUOTA : offer.quota();
        if (quota < 1 || quota > 1_000_000) throw new IllegalArgumentException("Hạn mức Flash Sale không hợp lệ");
        return allocations.createIfAbsent(id(campaign.id(), offer.productId()), campaign.id(), offer.productId(), quota);
    }

    @Transactional
    public void reserve(String orderId, String campaignId, String productId, int quantity, java.math.BigDecimal price) {
        FlashSaleAllocation existing = allocations.findById(id(campaignId, productId)).orElse(null);
        if (existing != null && existing.reservations().containsKey(orderId)) {
            if (Integer.valueOf(quantity).equals(existing.reservations().get(orderId))) return;
            throw new ConflictException("Đơn hàng đã giữ hạn mức Flash Sale với số lượng khác");
        }
        FlashSale campaign = campaigns.findById(campaignId)
                .orElseThrow(() -> new ConflictException("Chương trình Flash Sale không tồn tại"));
        java.time.Instant now = java.time.Instant.now();
        if (!campaign.active() || campaign.startsAt() == null || campaign.endsAt() == null
                || now.isBefore(campaign.startsAt()) || !now.isBefore(campaign.endsAt())) {
            throw new ConflictException("Chương trình Flash Sale đã hết hạn hoặc chưa có hiệu lực");
        }
        FlashSale.Offer offer = campaign.offers() == null ? null : campaign.offers().stream()
                .filter(candidate -> productId.equals(candidate.productId())).findFirst().orElse(null);
        if (offer == null || price == null || offer.salePrice().compareTo(price) != 0) {
            throw new ConflictException("Giá Flash Sale của đơn hàng không khớp chương trình");
        }
        FlashSaleAllocation current = allocation(campaign, offer);
        allocations.reserve(current.id(), orderId, quantity);
    }

    public void release(String orderId, String campaignId, String productId, int quantity) {
        allocations.release(id(campaignId, productId), orderId, quantity);
    }

    public void finalizeReservation(String orderId, String campaignId, String productId, int quantity) {
        allocations.finalizeReservation(id(campaignId, productId), orderId, quantity);
    }

    private static String id(String campaignId, String productId) { return campaignId + ":" + productId; }
}
