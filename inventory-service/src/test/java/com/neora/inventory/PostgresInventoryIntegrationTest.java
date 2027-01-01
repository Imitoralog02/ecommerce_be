package com.neora.inventory;

import com.neora.inventory.flashsale.*;
import com.neora.inventory.inventory.*;
import com.neora.inventory.reference.Product;
import com.neora.inventory.reference.ProductRepository;
import com.neora.shared.error.ConflictException;
import com.neora.shared.testing.PostgresTestDatabase;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@EnabledIfEnvironmentVariable(named = "BUSINESS_TEST_DB_URL", matches = ".+")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PostgresInventoryIntegrationTest {
    private PostgresTestDatabase database;
    private InventoryRepository inventory;
    private FlashSaleAllocationRepository allocations;
    private InventoryService service;
    private final ProductRepository products = mock(ProductRepository.class);
    private FlashSaleRepository campaigns;

    @BeforeAll void connect() {
        database = new PostgresTestDatabase("inventory");
        database.context().registerBean(ProductRepository.class, () -> products);
        database.context().register(InventoryRepository.class, FlashSaleAllocationRepository.class, FlashSaleRepository.class,
                InventoryService.class, FlashSaleAllocationService.class);
        database.context().refresh();
        inventory = database.context().getBean(InventoryRepository.class);
        allocations = database.context().getBean(FlashSaleAllocationRepository.class);
        campaigns = database.context().getBean(FlashSaleRepository.class);
        service = database.context().getBean(InventoryService.class);
    }

    @AfterAll void cleanup() { if (database != null) database.close(); }

    @Test void stockCannotReferToMissingProductReference() {
        assertThatThrownBy(()->database.jdbc().update("INSERT INTO inventory.inventory_variants(id,product_id,size,color,available) VALUES (?,?,'M','Black',2)",UUID.randomUUID().toString(),"missing-product"))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }

    @Test void seedingSeveralVariantsInOneTransactionDoesNotReuseMovementContext() {
        var transaction=new org.springframework.transaction.support.TransactionTemplate(database.context().getBean(org.springframework.transaction.PlatformTransactionManager.class));
        var variants=new java.util.ArrayList<String>();
        transaction.executeWithoutResult(status->{
            for(int index=0;index<3;index++) {
                String sku=seed("multi-seed-"+UUID.randomUUID(),0);variants.add(sku);
                inventory.adjust(sku,5,"demo-"+sku,"fixture","Initial receipt");
            }
        });
        for(String sku:variants) {
            assertThat(inventory.findById(sku).orElseThrow().available()).isEqualTo(5);
            assertThat(database.jdbc().queryForObject("SELECT sum(delta_available) FROM inventory.stock_movements WHERE variant_id=?",Long.class,sku)).isEqualTo(5);
        }
    }

    @Test void concurrentReservationsCannotOversell() throws Exception {
        String sku = seed("product-" + UUID.randomUUID(), 1);
        var results = PostgresTestDatabase.concurrently(IntStream.range(0, 8).mapToObj(i -> (Callable<Boolean>) () -> {
            try { inventory.reserve(sku, "order-" + i, 1); return true; }
            catch (ConflictException expected) { return false; }
        }).toList());
        assertThat(results).filteredOn(Boolean.TRUE::equals).hasSize(1);
        assertThat(inventory.findById(sku).orElseThrow().available()).isZero();
        assertThat(inventory.findById(sku).orElseThrow().reservations()).hasSize(1);
    }

    @Test void reservationRetryReleaseAndFinalizeAreIdempotent() {
        String sku = seed("product-" + UUID.randomUUID(), 5);
        inventory.reserve(sku, "order", 2);
        inventory.reserve(sku, "order", 2);
        assertThatThrownBy(() -> inventory.reserve(sku, "order", 1)).isInstanceOf(ConflictException.class);
        inventory.release(sku, "order", 1);
        assertThat(inventory.findById(sku).orElseThrow().available()).isEqualTo(3);
        inventory.release(sku, "order", 2);
        inventory.release(sku, "order", 2);
        assertThat(inventory.findById(sku).orElseThrow().available()).isEqualTo(5);
        inventory.reserve(sku, "delivered", 2);
        inventory.finalizeReservation(sku, "delivered", 2);
        inventory.finalizeReservation(sku, "delivered", 2);
        assertThat(inventory.findById(sku).orElseThrow().available()).isEqualTo(3);
        assertThat(inventory.findById(sku).orElseThrow().reservations()).isEmpty();
    }

    @Test void flashSaleQuotaConflictRollsBackStockAndEarlierQuotaWrites() {
        String product = "product-" + UUID.randomUUID();
        String sku = seed(product, 5);
        String sale = "sale-" + UUID.randomUUID();
        var offer = new FlashSale.Offer(product, BigDecimal.TEN, 1);
        campaigns.insert(new FlashSale(sale, "Sale",
                Instant.now().minusSeconds(60), Instant.now().plusSeconds(600), true, List.of(offer)));
        allocations.createIfAbsent(sale + ":" + product, sale, product, 1);
        allocations.reserve(sale + ":" + product, "another-order", 1);
        String order = "ord_" + "a".repeat(64);
        assertThatThrownBy(() -> service.reserve(order,
                List.of(new InventoryService.Line(product, "M", "Black", 1, sale, BigDecimal.TEN))))
                .isInstanceOf(ConflictException.class);
        assertThat(inventory.findById(sku).orElseThrow().available()).isEqualTo(5);
        assertThat(inventory.findById(sku).orElseThrow().reservations()).isEmpty();
    }

    @Test void failedRetryDoesNotReleaseExistingCommittedHold() {
        String firstProduct = "first-" + UUID.randomUUID();
        String secondProduct = "second-" + UUID.randomUUID();
        String first = seed(firstProduct, 5);
        String second = seed(secondProduct, 0);
        String order = "ord_" + "b".repeat(64);
        inventory.reserve(first, order, 1);
        assertThatThrownBy(() -> service.reserve(order, List.of(
                new InventoryService.Line(firstProduct, "M", "Black", 1),
                new InventoryService.Line(secondProduct, "M", "Black", 1)))).isInstanceOf(ConflictException.class);
        assertThat(inventory.findById(first).orElseThrow().available()).isEqualTo(4);
        assertThat(inventory.findById(first).orElseThrow().reservations()).containsEntry(order, 1);
        assertThat(inventory.findById(second).orElseThrow().available()).isZero();
    }

    @Test void concurrentQuotaReservationsHaveOneWinnerAndRetryDoesNotChargeAgain() throws Exception {
        String id = "sale:" + UUID.randomUUID();
        ProductTestData.insert(database.jdbc(), id);
        campaigns.insert(new FlashSale(id, "Sale", Instant.now().minusSeconds(60), Instant.now().plusSeconds(600),
                true, List.of(new FlashSale.Offer(id, BigDecimal.TEN, 1))));
        allocations.createIfAbsent(id, id, id, 1);
        var results = PostgresTestDatabase.concurrently(IntStream.range(0, 8).mapToObj(i -> (Callable<Boolean>) () -> {
            try { allocations.reserve(id, "order-" + i, 1); return true; }
            catch (ConflictException expected) { return false; }
        }).toList());
        assertThat(results).filteredOn(Boolean.TRUE::equals).hasSize(1);
        var held = allocations.findById(id).orElseThrow();
        String winner = held.reservations().keySet().iterator().next();
        allocations.reserve(id, winner, 1);
        allocations.release(id, winner, 1);
        allocations.release(id, winner, 1);
        assertThat(allocations.findById(id).orElseThrow().available()).isEqualTo(1);
    }

    private String seed(String productId, int quantity) {
        return seed(productId,quantity,InventoryService.variantId(productId,"M","Black"));
    }

    private String seed(String productId, int quantity, String id) {
        ProductTestData.insert(database.jdbc(), productId);
        Product product = mock(Product.class);
        when(product.active()).thenReturn(true);
        when(product.availableSizes()).thenReturn(List.of("M"));
        when(product.colorNames()).thenReturn(List.of("Black"));
        when(products.findById(productId)).thenReturn(Optional.of(product));
        inventory.seed(new InventoryVariant(id, productId, "M", "Black", quantity, Map.of()));
        return id;
    }

    @Test void importedUuidStockCanBeReservedReleasedAndFinalizedWithoutRewritingHistory() {
        String product="product-"+UUID.randomUUID();
        String sku=seed(product,20,UUID.randomUUID().toString());
        var lines=List.of(new InventoryService.Line(product,"M","Black",2));
        var manager=new InventoryManagementService(inventory,products);
        assertThat(manager.create(product,"M","Black")).isEqualTo(sku);
        assertThat(manager.variant(product,"M","Black")).isEqualTo(sku);
        assertThat(service.availability(product,"M","Black").available()).isEqualTo(20);

        String cancelled="ord_"+UUID.randomUUID().toString().replace("-","").repeat(2);
        service.reserve(cancelled,lines);
        service.reserve(cancelled,lines);
        assertThat(service.availability(product,"M","Black").available()).isEqualTo(18);
        service.release(cancelled,lines);
        service.release(cancelled,lines);
        assertThat(service.availability(product,"M","Black").available()).isEqualTo(20);

        String completed="ord_"+UUID.randomUUID().toString().replace("-","").repeat(2);
        service.reserve(completed,lines);
        service.finalizeReservation(completed,lines);
        service.finalizeReservation(completed,lines);
        assertThat(service.availability(product,"M","Black").available()).isEqualTo(18);
        assertThat(database.jdbc().queryForObject(
                "SELECT count(*) FROM inventory.inventory_variants WHERE product_id=?",Long.class,product)).isEqualTo(1);
        assertThat(database.jdbc().queryForObject(
                "SELECT count(*) FROM inventory.stock_movements WHERE variant_id=? AND kind='OPENING'",Long.class,sku)).isEqualTo(1);
        assertThat(database.jdbc().queryForObject(
                "SELECT sum(delta_available) FROM inventory.stock_movements WHERE variant_id=?",Long.class,sku)).isEqualTo(18);
    }

    @Test void releaseBeforeReservePersistsTombstoneAndBlocksLateRequest() {
        String product="product-"+UUID.randomUUID(); String sku=seed(product,5);
        String order="ord_"+UUID.randomUUID().toString().replace("-","").repeat(2);
        var lines=List.of(new InventoryService.Line(product,"M","Black",2));
        service.release(order,lines);
        service.release(order,lines);
        assertThatThrownBy(() -> service.reserve(order,lines)).isInstanceOf(ConflictException.class);
        assertThat(inventory.findById(sku).orElseThrow().available()).isEqualTo(5);
        assertThat(database.jdbc().queryForObject("SELECT state FROM inventory.reservation_batches WHERE order_id=?",String.class,order)).isEqualTo("RELEASED");
    }

    @Test void completedBatchCannotBeReservedOrReleasedAgainAndLedgerBalances() {
        String product="product-"+UUID.randomUUID(); String sku=seed(product,5);
        String order="ord_"+UUID.randomUUID().toString().replace("-","").repeat(2);
        var lines=List.of(new InventoryService.Line(product,"M","Black",2));
        service.reserve(order,lines); service.reserve(order,lines);
        service.finalizeReservation(order,lines); service.finalizeReservation(order,lines);
        assertThatThrownBy(() -> service.reserve(order,lines)).isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> service.release(order,lines)).isInstanceOf(ConflictException.class);
        assertThat(inventory.findById(sku).orElseThrow().available()).isEqualTo(3);
        assertThat(database.jdbc().queryForObject("SELECT sum(delta_available) FROM inventory.stock_movements WHERE variant_id=?",Long.class,sku)).isEqualTo(3);
        assertThat(database.jdbc().queryForObject("SELECT count(*) FROM inventory.stock_movements WHERE variant_id=? AND kind='FINALIZE'",Long.class,sku)).isEqualTo(1);
        assertThatThrownBy(() -> database.jdbc().update("DELETE FROM inventory.stock_movements WHERE variant_id=?",sku))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }

    @Test void changedLinesCannotReleaseCommittedStockAndAdjustmentRetryIsAuditedOnce() {
        String product="product-"+UUID.randomUUID(); String sku=seed(product,5);
        String order="ord_"+UUID.randomUUID().toString().replace("-","").repeat(2);
        service.reserve(order,List.of(new InventoryService.Line(product,"M","Black",1)));
        assertThatThrownBy(() -> service.release(order,List.of(new InventoryService.Line(product,"M","Black",2))))
                .isInstanceOf(ConflictException.class);
        assertThat(inventory.findById(sku).orElseThrow().available()).isEqualTo(4);
        String operation=UUID.randomUUID().toString();
        assertThat(inventory.adjust(sku,3,operation,"admin","Received shipment")).isEqualTo(7);
        assertThat(inventory.adjust(sku,3,operation,"admin","Received shipment")).isEqualTo(7);
        assertThatThrownBy(() -> inventory.adjust(sku,4,operation,"admin","Received shipment")).isInstanceOf(ConflictException.class);
        assertThat(database.jdbc().queryForObject("SELECT count(*) FROM inventory.stock_movements WHERE operation_key=?",Long.class,operation)).isEqualTo(1);
    }

    @Test void concurrentReserveAndCancelAlwaysLeaveStockReleased() throws Exception {
        String product="product-"+UUID.randomUUID(); String sku=seed(product,5);
        String order="ord_"+UUID.randomUUID().toString().replace("-","").repeat(2);
        var lines=List.of(new InventoryService.Line(product,"M","Black",2));
        PostgresTestDatabase.concurrently(List.of(
                () -> { try { service.reserve(order,lines); } catch(ConflictException alreadyCancelled) { } return true; },
                () -> { service.release(order,lines); return true; }));
        assertThat(inventory.findById(sku).orElseThrow().available()).isEqualTo(5);
        assertThat(inventory.findById(sku).orElseThrow().reservations()).isEmpty();
    }
}
