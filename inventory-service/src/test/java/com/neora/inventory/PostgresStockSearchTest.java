package com.neora.inventory;

import com.neora.inventory.admin.*;
import com.neora.inventory.inventory.*;
import com.neora.inventory.reference.ProductRepository;
import com.neora.shared.error.NotFoundException;
import com.neora.shared.testing.PostgresTestDatabase;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="BUSINESS_TEST_DB_URL", matches=".+")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PostgresStockSearchTest {
    PostgresTestDatabase db;
    InventoryRepository stock;
    WarehouseRepository warehouses;
    String product;

    @BeforeAll void start() {
        db = new PostgresTestDatabase("stocksearch");
        db.context().register(InventoryRepository.class, ProductRepository.class, WarehouseRepository.class);
        db.context().refresh();
        stock = db.context().getBean(InventoryRepository.class);
        warehouses = db.context().getBean(WarehouseRepository.class);
        product = UUID.randomUUID().toString();
        db.context().getBean(ProductRepository.class).save(ProductTestData.product(product));
        db.jdbc().update("UPDATE catalog_ref.products SET title='Đầm đối soát',piece_number='SKU%_!SEARCH' WHERE id=?", product);
        db.jdbc().update("INSERT INTO catalog_ref.product_colors(product_id,position,color_code,color_name) VALUES (?,2,'#ff0000','Đỏ son')", product);
        for (int i = 0; i < 105; i++) {
            db.jdbc().update("INSERT INTO catalog_ref.product_sizes(product_id,position,size) VALUES (?,?,?)", product, i + 2, "SIZE-" + i);
            String id = "search-" + String.format("%03d", i);
            stock.seed(new InventoryVariant(id, product, "SIZE-" + i, i == 104 ? "Đỏ son" : "Black", 10, Map.of()));
        }
        stock.reserve("search-104", "search-order-one", 3);
        stock.reserve("search-104", "search-order-two", 2);
        stock.reserve("search-103", "search-order-empty", 10);
    }
    @AfterAll void close() { if (db != null) db.close(); }

    @Test void filtersFindRowsBeyondTheOriginalHundredAndSummariesIncludeAllMatches() {
        var page = warehouses.searchStock("default", null, 1, 100, "dam doi soat", WarehouseRepository.StockFilter.ALL);
        assertThat(page.content()).hasSize(5);
        assertThat(page.totalElements()).isEqualTo(105);
        assertThat(page.summary().available()).isEqualTo(1035);
        assertThat(page.summary().held()).isEqualTo(15);
        assertThat(page.summary().empty()).isEqualTo(1);
        assertThat(page.searchScope()).isEqualTo("ALL");
        var red = warehouses.searchStock("default", null, 0, 20, "do son", WarehouseRepository.StockFilter.HELD);
        assertThat(red.content()).singleElement().satisfies(row -> assertThat(row.get("variant_id")).isEqualTo("search-104"));
        assertThat(red.summary().held()).isEqualTo(5);
        var held = warehouses.searchStock("default", null, 0, 1, "", WarehouseRepository.StockFilter.HELD);
        assertThat(held.totalElements()).isEqualTo(2);
        assertThat(held.summary().held()).isEqualTo(15);
        assertThat(held.summary().available()).isEqualTo(5);
        assertThat(warehouses.searchStock("default", null, 0, 20, "SKU%_!SEARCH", WarehouseRepository.StockFilter.EMPTY).totalElements()).isEqualTo(1);
    }
    @Test void warehouseScopeNullBalancesAndOutOfRangePagesAreCorrect() {
        String other = warehouses.save(null, new WarehouseController.Edit("Kho tìm kiếm", "", 1, true), "admin").get("id").toString();
        var page = warehouses.searchStock(other, product, 0, 20, "SKU%_!SEARCH", WarehouseRepository.StockFilter.EMPTY);
        assertThat(page.totalElements()).isEqualTo(105);
        assertThat(page.summary().available()).isZero();
        assertThat(page.summary().held()).isZero();
        assertThat(page.summary().empty()).isEqualTo(105);
        assertThat(warehouses.searchStock(other, null, 99, 20, "", WarehouseRepository.StockFilter.ALL).content()).isEmpty();
        assertThat(warehouses.searchStock(other, null, 0, 20, "not-a-product", WarehouseRepository.StockFilter.ALL).totalElements()).isZero();
        assertThatThrownBy(() -> warehouses.searchStock("missing", null, 0, 20, "", WarehouseRepository.StockFilter.ALL)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> warehouses.searchStock(other, null, 0, 20, "a".repeat(201), WarehouseRepository.StockFilter.ALL)).isInstanceOf(IllegalArgumentException.class);
        assertThat(warehouses.stock("default", product, 0)).hasSize(100);
    }
}
