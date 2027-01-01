package com.neora.catalog;

import com.neora.catalog.legacy.InventoryRepository;
import com.neora.catalog.inventory.InventoryVariant;
import com.neora.catalog.product.ProductRepository;
import com.neora.shared.testing.PostgresTestDatabase;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfEnvironmentVariable(named="BUSINESS_TEST_DB_URL",matches=".+")
class PostgresWarehouseMigrationTest {
    @Test void assignsExistingAvailableAndHeldStockWithoutRewritingHistory() {
        try(var database=new PostgresTestDatabase("whupgrade","10")) {
            database.context().register(ProductRepository.class,InventoryRepository.class);
            database.context().refresh();
            database.context().getBean(ProductRepository.class).save(ProductTestData.product("old-product"));
            database.context().getBean(InventoryRepository.class).seed(new InventoryVariant("old-variant","old-product","M","Black",7,Map.of()));
            var jdbc=database.jdbc();
            jdbc.update("INSERT INTO inventory.reservation_batches(order_id,state,legacy_import) VALUES ('old-order','RESERVED',true)");
            jdbc.update("INSERT INTO inventory.inventory_reservations(variant_id,order_id,quantity) VALUES ('old-variant','old-order',3)");
            var history=jdbc.queryForList("SELECT * FROM inventory.stock_movements ORDER BY id");
            var holds=jdbc.queryForList("SELECT * FROM inventory.inventory_reservations");
            Flyway.configure().dataSource(database.url(),System.getenv("BUSINESS_TEST_DB_USERNAME"),System.getenv("BUSINESS_TEST_DB_PASSWORD"))
                    .target("11").schemas("public").defaultSchema("public").locations("classpath:db/migration").load().migrate();
            assertThat(jdbc.queryForObject("SELECT available FROM inventory.inventory_variants WHERE id='old-variant'",Integer.class)).isEqualTo(7);
            assertThat(jdbc.queryForObject("SELECT available FROM inventory.warehouse_balances WHERE warehouse_id='default' AND variant_id='old-variant'",Integer.class)).isEqualTo(7);
            assertThat(jdbc.queryForMap("SELECT warehouse_id,variant_id,order_id,quantity FROM inventory.warehouse_holds"))
                    .containsEntry("warehouse_id","default").containsEntry("variant_id","old-variant").containsEntry("order_id","old-order").containsEntry("quantity",3);
            assertThat(jdbc.queryForList("SELECT * FROM inventory.inventory_reservations")).isEqualTo(holds);
            assertThat(jdbc.queryForList("SELECT * FROM inventory.stock_movements ORDER BY id")).isEqualTo(history);
            assertThat(jdbc.queryForObject("SELECT name FROM inventory.warehouses WHERE id='default'",String.class)).isEqualTo("Kho mặc định");
        }
    }
}
