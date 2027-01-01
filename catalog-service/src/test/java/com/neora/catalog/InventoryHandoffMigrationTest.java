package com.neora.catalog;

import com.neora.shared.testing.PostgresTestDatabase;
import com.neora.catalog.product.ProductRepository;
import com.neora.catalog.inventory.*;
import com.neora.catalog.legacy.InventoryRepository;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import java.util.Map;
import static org.assertj.core.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="BUSINESS_TEST_DB_URL",matches=".+")
class InventoryHandoffMigrationTest {
    @Test void freshCatalogContainsOnlyCatalogBusinessSchemas(){
        try(var db=new PostgresTestDatabase("freshcatalog")){
            assertThat(db.jdbc().queryForObject("SELECT count(*) FROM pg_namespace WHERE nspname IN('inventory','ops')",Long.class)).isZero();
            assertThat(db.jdbc().queryForObject("SELECT count(*) FROM pg_tables WHERE schemaname='flash_sale' AND tablename LIKE '%allocation%'",Long.class)).isZero();
            assertThat(db.jdbc().queryForObject("SELECT count(*) FROM pg_tables WHERE schemaname='product'",Long.class)).isGreaterThan(0);
        }
    }
    @Test void populatedSourceCannotContractWithoutACompleteUnchangedHandoffReceipt(){
        try(var db=new PostgresTestDatabase("guardhandoff","12")){
            db.context().register(ProductRepository.class,InventoryRepository.class);db.context().refresh();
            db.context().getBean(ProductRepository.class).save(ProductTestData.product("preserve-product"));
            db.context().getBean(InventoryRepository.class).seed(new InventoryVariant("preserve-sku","preserve-product","M","Black",7,Map.of()));
            var flyway=Flyway.configure().dataSource(db.url(),System.getenv("BUSINESS_TEST_DB_USERNAME"),System.getenv("BUSINESS_TEST_DB_PASSWORD"))
                    .schemas("public").defaultSchema("public").locations("classpath:db/migration").load();
            assertThatThrownBy(flyway::migrate).hasStackTraceContaining("verified transfer first");
            assertThat(db.jdbc().queryForObject("SELECT available FROM inventory.inventory_variants WHERE id='preserve-sku'",Integer.class)).isEqualTo(7);
            db.jdbc().update("UPDATE ops.service_ownership SET owner_service='inventory',manifest_sha256=repeat('a',64),verified_at=CURRENT_TIMESTAMP,expected_source='{}'");
            assertThatThrownBy(flyway::migrate).hasStackTraceContaining("handoff proof differs");
            assertThat(db.jdbc().queryForObject("SELECT available FROM inventory.inventory_variants WHERE id='preserve-sku'",Integer.class)).isEqualTo(7);
        }
    }
}
