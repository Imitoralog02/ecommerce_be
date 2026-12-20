package com.neora.catalog;

import com.neora.catalog.product.Product;
import com.neora.catalog.product.ProductRepository;
import com.neora.shared.testing.PostgresTestDatabase;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.dao.DataIntegrityViolationException;
import java.util.List;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "BUSINESS_TEST_DB_URL", matches = ".+")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PostgresProductIntegrationTest {
    private PostgresTestDatabase database;
    private ProductRepository products;

    @BeforeAll void connect() {
        database = new PostgresTestDatabase("products");
        database.context().register(ProductRepository.class);
        database.context().refresh();
        products = database.context().getBean(ProductRepository.class);
    }
    @AfterAll void close() { if (database != null) database.close(); }

    @Test void preservesAllProductFieldsAndOrderedVariantOptions() {
        Product product = ProductTestData.product(UUID.randomUUID().toString());
        assertThat(products.save(product)).isEqualTo(product);
        assertThat(products.findById(product.id())).contains(product);
    }

    @Test void literalSearchMatchesVietnameseCategoryBrandAndStablePagination() {
        String marker = "marker-" + UUID.randomUUID();
        products.saveAll(List.of(ProductTestData.product(marker + "-b"), ProductTestData.product(marker + "-a")));
        assertThat(products.countSearch(marker, "áo")).isEqualTo(2);
        assertThat(products.search(marker, "ÁO", 0, 1)).extracting(Product::id).containsExactly(marker + "-a");
        assertThat(products.search(marker, "ÁO", 1, 1)).extracting(Product::id).containsExactly(marker + "-b");
        assertThat(products.countSearch("%", null)).isZero();
        assertThat(products.countSearch("' OR true --", null)).isZero();
        assertThat(products.countSearch("NÉORA", "áo")).isGreaterThanOrEqualTo(2);
    }

    @Test void invalidChildWriteRollsBackParentAndDoesNotDamageExistingOptions() {
        Product p = products.save(ProductTestData.product(UUID.randomUUID().toString()));
        Product invalid = new Product(p.id(), p.pieceNumber(), "Changed", p.brand(), p.subCategory(), p.category(),
                p.price(), p.originalPrice(), p.composition(), p.description(), List.of("M", "M"),
                p.availableColors(), p.colorNames(), p.imageType(), p.imagePath(), p.tag(), p.heroPiece(), p.rating(),
                p.reviewCount(), p.soldCount(), p.active(), p.createdAt(), p.updatedAt());
        assertThatThrownBy(() -> products.save(invalid)).isInstanceOf(DataIntegrityViolationException.class);
        assertThat(products.findById(p.id())).contains(p);
    }

    @Test void inventoryAndFlashSaleCannotReferToMissingProducts() {
        assertThatThrownBy(() -> database.jdbc().update(
                "INSERT INTO inventory.inventory_variants VALUES (?, ?, 'M', 'Black', 2)", UUID.randomUUID().toString(), "missing"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
