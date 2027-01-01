package com.neora.inventory.flashsale;

import com.neora.shared.error.ConflictException;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class FlashSaleAllocationServiceTest {
    private static final String ORDER = "ord_" + "a".repeat(64);
    private final FlashSaleAllocationRepository allocations = mock(FlashSaleAllocationRepository.class);
    private final FlashSaleRepository campaigns = mock(FlashSaleRepository.class);
    private final FlashSaleAllocationService service = new FlashSaleAllocationService(allocations, campaigns);
    private final FlashSale.Offer offer = new FlashSale.Offer("product-1", BigDecimal.valueOf(399000), 2);

    @Test void validCampaignReservesQuotaInPostgres() {
        campaign(Instant.now().plusSeconds(3600));
        when(allocations.createIfAbsent("sale:product-1", "sale", "product-1", 2))
                .thenReturn(allocation(Map.of()));
        service.reserve(ORDER, "sale", "product-1", 1, offer.salePrice());
        verify(allocations).reserve("sale:product-1", ORDER, 1);
    }

    @Test void repositoryQuotaConflictIsReturned() {
        campaign(Instant.now().plusSeconds(3600));
        when(allocations.createIfAbsent(anyString(), anyString(), anyString(), anyInt())).thenReturn(allocation(Map.of()));
        doThrow(new ConflictException("quota")).when(allocations).reserve(anyString(), anyString(), anyInt());
        assertThatThrownBy(() -> service.reserve(ORDER, "sale", "product-1", 1, offer.salePrice()))
                .isInstanceOf(ConflictException.class);
    }

    @Test void releaseUsesMatchingReservation() {
        service.release(ORDER, "sale", "product-1", 1);
        verify(allocations).release("sale:product-1", ORDER, 1);
    }

    @Test void expiredCampaignCannotClaimNewReservation() {
        campaign(Instant.now().minusSeconds(1));
        assertThatThrownBy(() -> service.reserve(ORDER, "sale", "product-1", 1, offer.salePrice()))
                .isInstanceOf(ConflictException.class).hasMessageContaining("hết hạn");
        verify(allocations, never()).reserve(anyString(), anyString(), anyInt());
    }

    @Test void retryOfExistingReservationWorksAfterCampaignExpires() {
        when(allocations.findById("sale:product-1")).thenReturn(Optional.of(allocation(Map.of(ORDER, 1))));
        service.reserve(ORDER, "sale", "product-1", 1, offer.salePrice());
        verifyNoInteractions(campaigns);
        verify(allocations, never()).reserve(anyString(), anyString(), anyInt());
    }

    @Test void mismatchedRetryAndChangedPriceAreRejected() {
        when(allocations.findById("sale:product-1")).thenReturn(Optional.of(allocation(Map.of(ORDER, 2))));
        assertThatThrownBy(() -> service.reserve(ORDER, "sale", "product-1", 1, offer.salePrice()))
                .isInstanceOf(ConflictException.class);
        reset(allocations);
        campaign(Instant.now().plusSeconds(3600));
        assertThatThrownBy(() -> service.reserve(ORDER, "sale", "product-1", 1, BigDecimal.ONE))
                .isInstanceOf(ConflictException.class).hasMessageContaining("Giá");
    }

    private void campaign(Instant end) {
        when(campaigns.findById("sale")).thenReturn(Optional.of(new FlashSale("sale", "Sale",
                Instant.now().minusSeconds(3600), end, true, List.of(offer))));
    }
    private FlashSaleAllocation allocation(Map<String, Integer> holds) {
        return new FlashSaleAllocation("sale:product-1", "sale", "product-1", 2, 2, holds);
    }
}
