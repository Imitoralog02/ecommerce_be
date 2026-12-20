package com.neora.catalog.product;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class CatalogSeederTest {
    @Test
    void demoVariantsMatchFlutterCatalog() {
        var products = CatalogSeeder.demoProducts(Instant.parse("2026-10-21T00:00:00Z"));
        assertThat(products).hasSize(8);
        var byId = products.stream().collect(Collectors.toMap(Product::id, product -> product));
        assertThat(byId.get("prod_knit_sweater").colorNames()).containsExactly("Xanh Rêu", "Be Yến Mạch");
        assertThat(byId.get("prod_hoodie_lavender").colorNames()).containsExactly("Be Cát", "Xanh Rêu");
        assertThat(byId.get("prod_linen_shirt").colorNames()).containsExactly("Trắng Ngà", "Be Cát", "Xanh Nhạt");
        assertThat(byId.get("prod_jeans_wide").colorNames()).containsExactly("Xám Than", "Kem Đá");
        assertThat(byId.get("prod_sneaker_white").colorNames()).containsExactly("Trắng Kem");
        assertThat(byId.get("prod_leather_bag").colorNames()).containsExactly("Nâu Da Bò", "Đen");
        assertThat(byId.get("prod_dress_floral_side").colorNames()).containsExactly("Kem Tự Nhiên");
        assertThat(byId.get("prod_knit_sweater").availableColors()).containsExactly("#566349", "#E5DFC9");
        assertThat(byId.get("prod_knit_sweater").composition()).isEqualTo("Linen & sợi dệt tự nhiên thoáng nhẹ");
    }

    @Test
    void existingCatalogIsNeverOverwritten() {
        ProductRepository repository = mock(ProductRepository.class);
        when(repository.count()).thenReturn(8L);

        new CatalogSeeder(repository).run();

        verify(repository, never()).save(any(Product.class));
        verify(repository, never()).saveAll(any());
    }

}
