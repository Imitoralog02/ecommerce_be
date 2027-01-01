package com.neora.inventory;

import com.neora.inventory.admin.*;
import com.neora.inventory.inventory.*;
import com.neora.inventory.reference.ProductRepository;
import com.neora.shared.admin.CreationRequests;
import com.neora.shared.error.*;
import com.neora.shared.security.AuthenticatedUser;
import com.neora.shared.testing.PostgresTestDatabase;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.dao.DataIntegrityViolationException;
import tools.jackson.databind.ObjectMapper;

import java.util.*;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="BUSINESS_TEST_DB_URL",matches=".+")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PostgresWarehouseTest {
    PostgresTestDatabase db;
    InventoryRepository stock;
    WarehouseRepository warehouses;
    CreationRequests creates;
    AdminInventoryController adjustments;
    @BeforeAll void start() {
        db=new PostgresTestDatabase("warehouse");
        db.context().registerBean(ObjectMapper.class,()->new ObjectMapper());
        db.context().register(InventoryRepository.class,ProductRepository.class,WarehouseRepository.class,CreationRequests.class,
                InventoryManagementService.class,AdminInventoryController.class);
        db.context().refresh();
        stock=db.context().getBean(InventoryRepository.class);
        warehouses=db.context().getBean(WarehouseRepository.class);
        creates=db.context().getBean(CreationRequests.class);
        adjustments=db.context().getBean(AdminInventoryController.class);
    }
    @AfterAll void close(){if(db!=null)db.close();}
    String variant(){String id=UUID.randomUUID().toString();db.context().getBean(ProductRepository.class).save(ProductTestData.product(id));stock.seed(new InventoryVariant(id,id,"M","Black",10,Map.of()));return id;}
    String warehouse(){return warehouses.save(null,new WarehouseController.Edit("Kho "+UUID.randomUUID(),"",1,true),"operator").get("id").toString();}
    int available(String warehouse,String variant){return db.jdbc().queryForObject("SELECT COALESCE((SELECT available FROM inventory.warehouse_balances WHERE warehouse_id=? AND variant_id=?),0)",Integer.class,warehouse,variant);}
    void invariant(String variant){assertThat(db.jdbc().queryForObject("SELECT available FROM inventory.inventory_variants WHERE id=?",Long.class,variant)).isEqualTo(db.jdbc().queryForObject("SELECT sum(available) FROM inventory.warehouse_balances WHERE variant_id=?",Long.class,variant));assertThat(db.jdbc().queryForObject("SELECT COALESCE(sum(quantity),0) FROM inventory.inventory_reservations WHERE variant_id=?",Long.class,variant)).isEqualTo(db.jdbc().queryForObject("SELECT COALESCE(sum(quantity),0) FROM inventory.warehouse_holds WHERE variant_id=?",Long.class,variant));}
    @Test void transfersPreserveAggregateAndCannotMoveHeldUnits(){
        String variant=variant(),other=warehouse(),order="order-"+UUID.randomUUID();
        warehouses.transfer(new WarehouseController.Transfer(variant,"default",other,4,"Điều chuyển thực tế"),"operator",UUID.randomUUID());
        assertThat(available("default",variant)).isEqualTo(6);assertThat(available(other,variant)).isEqualTo(4);invariant(variant);
        stock.reserve(variant,order,8);invariant(variant);assertThat(available("default",variant)).isZero();assertThat(available(other,variant)).isEqualTo(2);
        assertThatThrownBy(()->warehouses.transfer(new WarehouseController.Transfer(variant,"default",other,1,"Không lấy hàng giữ"),"operator",UUID.randomUUID())).isInstanceOf(ConflictException.class);
        assertThatThrownBy(()->warehouses.save(other,new WarehouseController.Edit("Kho khóa", "",1,false),"operator")).isInstanceOf(ConflictException.class);
        stock.release(variant,order,8);stock.release(variant,order,8);invariant(variant);
        assertThat(available("default",variant)).isEqualTo(6);assertThat(available(other,variant)).isEqualTo(4);
    }
    @Test void finalizeRemovesHoldsWithoutReturningDeliveredStock(){
        String variant=variant(),other=warehouse(),order="order-"+UUID.randomUUID();
        warehouses.transfer(new WarehouseController.Transfer(variant,"default",other,5,"Chuyển kho"),"operator",UUID.randomUUID());
        stock.reserve(variant,order,8);stock.finalizeReservation(variant,order,8);stock.finalizeReservation(variant,order,8);invariant(variant);
        assertThat(available("default",variant)+available(other,variant)).isEqualTo(2);
        assertThat(db.jdbc().queryForObject("SELECT sum(quantity) FROM inventory.warehouse_movements WHERE variant_id=? AND kind='FINALIZE'",Long.class,variant)).isEqualTo(8);
    }
    @Test void warehouseAdjustmentsRetryOnceAndCannotChangeDestination(){
        String variant=variant(),other=warehouse(),key="ADMIN:"+UUID.randomUUID();
        stock.adjust(variant,3,key,"operator","Nhập hàng",other);stock.adjust(variant,3,key,"operator","Nhập hàng",other);
        assertThat(available(other,variant)).isEqualTo(3);invariant(variant);
        assertThatThrownBy(()->stock.adjust(variant,3,key,"operator","Nhập hàng","default")).isInstanceOf(ConflictException.class);
        assertThatThrownBy(()->stock.adjust(variant,-4,"ADMIN:"+UUID.randomUUID(),"operator","Giảm hàng",other)).isInstanceOf(ConflictException.class);
    }
    @Test void deferredChecksAndAppendOnlyHistoryRejectDirectDrift(){
        String variant=variant();
        assertThatThrownBy(()->db.jdbc().update("UPDATE inventory.warehouse_balances SET available=available+1 WHERE variant_id=?",variant)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(()->db.jdbc().update("DELETE FROM inventory.warehouse_movements WHERE variant_id=?",variant)).isInstanceOf(DataIntegrityViolationException.class);
        invariant(variant);
    }
    @Test void concurrentReserveAndTransferNeverOversell()throws Exception{
        String variant=variant(),other=warehouse(),order="order-"+UUID.randomUUID();
        PostgresTestDatabase.concurrently(List.<Callable<Boolean>>of(()->{stock.reserve(variant,order,8);return true;},()->{try{warehouses.transfer(new WarehouseController.Transfer(variant,"default",other,8,"Chuyển song song"),"operator",UUID.randomUUID());return true;}catch(ConflictException conflict){return false;}}));
        invariant(variant);assertThat(available("default",variant)+available(other,variant)).isEqualTo(2);
    }
    @Test void createRetriesCommitOneResultAndRecoveryIsActorScoped()throws Exception{
        String actor=UUID.randomUUID().toString();UUID key=UUID.randomUUID();var calls=new AtomicInteger();
        var input=new WarehouseController.Edit("Kho retry "+actor,"",1,true);
        var results=PostgresTestDatabase.concurrently(IntStream.range(0,4).mapToObj(i->(Callable<Map>)()->creates.execute("warehouse",actor,key,input,Map.class,()->{calls.incrementAndGet();return warehouses.save(null,input,actor);})).toList());
        assertThat(calls.get()).isEqualTo(1);assertThat(results.stream().map(row->row.get("id")).distinct()).hasSize(1);
        assertThat(creates.lookup("warehouse",actor,key).get("id")).isEqualTo(results.getFirst().get("id"));
        assertThatThrownBy(()->creates.lookup("warehouse","other",key)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(()->creates.execute("warehouse",actor,key,Map.of("different",true),Map.class,Map::of)).isInstanceOf(ConflictException.class);
    }
    @Test void keyedAdjustmentReplaysOriginalResponseWithoutAdjustingStockAgain() {
        String variant=variant();
        var actor=new AuthenticatedUser(UUID.randomUUID().toString(),"admin@example.test","ADMIN");
        String key=UUID.randomUUID().toString();
        var input=new AdminInventoryController.Adjustment("M","Black",3,"Nhập hàng");
        var first=adjustments.adjust(variant,actor,key,input);
        assertThat(first).isEqualTo(Map.of("available",13));
        assertThat(creates.lookup("stock-adjustment",actor.id(),UUID.fromString(key))).isEqualTo(first);

        stock.adjust(variant,2,"ADMIN:"+UUID.randomUUID(),actor.id(),"Nhập thêm hàng");
        assertThat(adjustments.adjust(variant,actor,key,input)).isEqualTo(first);
        assertThat(available("default",variant)).isEqualTo(15);
        assertThat(db.jdbc().queryForObject("SELECT count(*) FROM inventory.stock_movements WHERE operation_key=?",Long.class,"ADMIN:"+key)).isEqualTo(1);
        invariant(variant);
    }
    @Test void keyedAdjustmentReadsLegacyMapResponse() {
        String variant=variant();
        var actor=new AuthenticatedUser(UUID.randomUUID().toString(),"admin@example.test","ADMIN");
        UUID key=UUID.randomUUID();
        var input=new AdminInventoryController.Adjustment("M","Black",3,"Nhập hàng");
        stock.adjust(variant,3,"ADMIN:"+key,actor.id(),input.reason());
        var json=db.context().getBean(ObjectMapper.class);
        db.jdbc().update("INSERT INTO admin.creation_requests(scope,actor_id,request_key,submission,response) VALUES('stock-adjustment',?,?::uuid,?::jsonb,?::jsonb)",
                actor.id(),key.toString(),json.writeValueAsString(Map.of("productId",variant,"input",input)),"{\"available\":13}");

        assertThat(adjustments.adjust(variant,actor,key.toString(),input)).isEqualTo(Map.of("available",13));
        assertThat(available("default",variant)).isEqualTo(13);
        assertThat(db.jdbc().queryForObject("SELECT count(*) FROM inventory.stock_movements WHERE operation_key=?",Long.class,"ADMIN:"+key)).isEqualTo(1);
        invariant(variant);
    }
}
