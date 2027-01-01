package com.neora.inventory.inventory;

import com.neora.inventory.reference.Product;
import com.neora.inventory.flashsale.FlashSaleAllocationService;
import com.neora.inventory.reference.ProductRepository;
import com.neora.shared.error.ConflictException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Optional;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class InventoryServiceTest {
    private static final String ORDER = "ord_" + "a".repeat(64);
    private final InventoryRepository repository = mock(InventoryRepository.class);
    private final ProductRepository products = mock(ProductRepository.class);
    private final FlashSaleAllocationService sales = mock(FlashSaleAllocationService.class);
    private final InventoryService inventory = new InventoryService(repository, products, sales);
    private final InventoryService.Line line = new InventoryService.Line("product-1", "M", "Đen", 2);

    @BeforeEach void productExists() {
        when(repository.prepareBatch(anyString(),anyString(),anyList(),anyString())).thenReturn(true);
        Product product = mock(Product.class);
        when(product.active()).thenReturn(true);
        when(product.availableSizes()).thenReturn(List.of("M", "L"));
        when(product.colorNames()).thenReturn(List.of("Đen"));
        when(products.findById("product-1")).thenReturn(Optional.of(product));
    }

    @Test void reservesOnlyAfterSerializingSameOrderRequests() {
        inventory.reserve(ORDER, List.of(line));
        var sequence = inOrder(repository);
        sequence.verify(repository).lockOrder(ORDER);
        sequence.verify(repository).reserve(InventoryService.variantId("product-1", "M", "Đen"), ORDER, 2);
    }

    @Test void sameSaleProductAcrossVariantsUsesOneAggregatedQuotaReservation() {
        var price = java.math.BigDecimal.valueOf(399000);
        var first = new InventoryService.Line("product-1", "M", "Đen", 1, "sale", price);
        var second = new InventoryService.Line("product-1", "L", "Đen", 2, "sale", price);
        inventory.reserve(ORDER, List.of(first, second));
        verify(sales).reserve(ORDER, "sale", "product-1", 3, price);
        inventory.release(ORDER, List.of(first, second));
        verify(sales).release(ORDER, "sale", "product-1", 3);
    }

    @Test void insufficientStockPropagatesAndDoesNotManuallyReleaseOtherRequestsHolds() {
        doThrow(new ConflictException("stock")).when(repository).reserve(anyString(), eq(ORDER), eq(2));
        assertThatThrownBy(() -> inventory.reserve(ORDER, List.of(line))).isInstanceOf(ConflictException.class);
        verify(repository, never()).release(anyString(), anyString(), anyInt());
        verifyNoInteractions(sales);
    }

    @Test void invalidVariantDoesNotChangeExistingReservations() {
        assertThatThrownBy(() -> inventory.reserve(ORDER,
                List.of(new InventoryService.Line("product-1", "XL", "Đen", 1))))
                .isInstanceOf(IllegalArgumentException.class);
        verify(repository, never()).reserve(anyString(), anyString(), anyInt());
        verify(repository, never()).release(anyString(), anyString(), anyInt());
    }

    @Test void finalizingDelegatesWithoutRestoringAvailableStock() {
        inventory.finalizeReservation(ORDER, List.of(line));
        verify(repository).finalizeReservation(InventoryService.variantId("product-1", "M", "Đen"), ORDER, 2);
        verify(repository, never()).release(anyString(), anyString(), anyInt());
    }

    @Test void duplicateVariantsAreMergedAndQuantityLimitIsEnforced() {
        inventory.reserve(ORDER, List.of(line, line));
        verify(repository).reserve(InventoryService.variantId("product-1", "M", "Đen"), ORDER, 4);
        assertThatThrownBy(() -> inventory.reserve(ORDER, List.of(
                new InventoryService.Line("product-1", "M", "Đen", 99), line)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test void importedVariantUsesStoredIdentityThroughoutItsLifecycle() {
        String importedId = "66d777f9-cac2-4b1c-8b82-cbcf4d52dbf8";
        when(repository.findIdByVariant("product-1", "M", "Đen")).thenReturn(Optional.of(importedId));
        when(repository.findById(importedId)).thenReturn(Optional.of(
                new InventoryVariant(importedId,"product-1","M","Đen",20,java.util.Map.of())));
        when(repository.isActive(importedId)).thenReturn(true);
        assertThat(inventory.availability("product-1","M","Đen").available()).isEqualTo(20);
        inventory.reserve(ORDER,List.of(line));
        inventory.release(ORDER,List.of(line));
        inventory.finalizeReservation(ORDER,List.of(line));
        verify(repository).reserve(importedId,ORDER,2);
        verify(repository).release(importedId,ORDER,2);
        verify(repository).finalizeReservation(importedId,ORDER,2);
    }

    @Test void inactiveImportedVariantStillHasZeroAvailability() {
        String importedId="imported-inactive";
        when(repository.findIdByVariant("product-1","M","Đen")).thenReturn(Optional.of(importedId));
        when(repository.findById(importedId)).thenReturn(Optional.of(
                new InventoryVariant(importedId,"product-1","M","Đen",20,java.util.Map.of())));
        assertThat(inventory.availability("product-1","M","Đen").available()).isZero();
    }
}
