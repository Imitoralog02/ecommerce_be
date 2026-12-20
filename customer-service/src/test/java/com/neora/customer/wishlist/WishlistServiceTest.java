package com.neora.customer.wishlist;

import com.neora.shared.error.ConflictException;
import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class WishlistServiceTest {
    private final WishlistRepository repository = mock(WishlistRepository.class);
    private final CatalogClient catalog = mock(CatalogClient.class);
    private final WishlistService service = new WishlistService(repository, catalog);

    @Test void unavailableProductDoesNotMakeWishlistUnreadable() {
        Instant added=Instant.now();
        when(repository.findById("user")).thenReturn(Optional.of(new Wishlist("user",List.of(new WishlistItem("gone",added)))));
        when(catalog.getProduct("gone")).thenThrow(new com.neora.shared.error.NotFoundException("gone"));
        assertThat(service.get("user").items()).singleElement().satisfies(item -> {
            assertThat(item.productId()).isEqualTo("gone"); assertThat(item.available()).isFalse(); assertThat(item.addedAt()).isEqualTo(added);
        });
    }

    @Test void addReturnsProductNeededByFlutterUiWithoutFetchingItTwice() {
        CatalogProductResponse product = mock(CatalogProductResponse.class);
        when(product.id()).thenReturn("product-1");
        when(product.title()).thenReturn("Đầm hoa wrap");
        when(catalog.getProduct("product-1")).thenReturn(product);
        when(repository.add(eq("user-1"), any(WishlistItem.class), eq(100)))
                .thenAnswer(call -> new Wishlist("user-1", List.of(call.getArgument(1, WishlistItem.class))));
        var response = service.add("user-1", " product-1 ");
        assertThat(response.items()).singleElement().satisfies(item -> {
            assertThat(item.productId()).isEqualTo("product-1");
            assertThat(item.product().title()).isEqualTo("Đầm hoa wrap");
        });
        verify(catalog, times(1)).getProduct("product-1");
    }

    @Test void removeOnlyChangesCurrentUsersWishlist() {
        when(repository.remove("user-1", "product-1")).thenReturn(Wishlist.empty("user-1"));
        assertThat(service.remove("user-1", "product-1").items()).isEmpty();
        verifyNoInteractions(catalog);
    }

    @Test void duplicateAddReturnsExistingItemTimestamp() {
        CatalogProductResponse product = mock(CatalogProductResponse.class);
        when(product.id()).thenReturn("product-1");
        when(catalog.getProduct("product-1")).thenReturn(product);
        Instant original = Instant.parse("2026-10-15T00:00:00Z");
        when(repository.add(eq("user-1"), any(), eq(100))).thenReturn(
                new Wishlist("user-1", List.of(new WishlistItem("product-1", original))));
        assertThat(service.add("user-1", "product-1").items().getFirst().addedAt()).isEqualTo(original);
    }

    @Test void fullWishlistRejectsNewItem() {
        when(catalog.getProduct("product-1")).thenReturn(mock(CatalogProductResponse.class));
        when(repository.add(eq("user-1"), any(), eq(100))).thenThrow(new ConflictException("full"));
        assertThatThrownBy(() -> service.add("user-1", "product-1")).isInstanceOf(ConflictException.class);
    }

    @Test void missingWishlistIsEmptyAndClearIsScopedToUser() {
        when(repository.findById("user-1")).thenReturn(Optional.empty());
        assertThat(service.get("user-1").items()).isEmpty();
        service.clear("user-1");
        verify(repository).deleteById("user-1");
        verifyNoInteractions(catalog);
    }
}
