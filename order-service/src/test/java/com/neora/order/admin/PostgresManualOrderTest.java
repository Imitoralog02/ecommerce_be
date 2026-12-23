package com.neora.order.admin;

import com.neora.order.ordering.*;
import com.neora.order.promotion.*;
import com.neora.shared.admin.CreationRequests;
import com.neora.shared.error.ConflictException;
import com.neora.shared.testing.PostgresTestDatabase;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.Callable;
import java.util.stream.IntStream;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@EnabledIfEnvironmentVariable(named="BUSINESS_TEST_DB_URL",matches=".+")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PostgresManualOrderTest {
    PostgresTestDatabase db;ManualOrderService service;OrderRepository orders;
    ManualOrderSources sources=mock(ManualOrderSources.class);
    @BeforeAll void start(){
        db=new PostgresTestDatabase("manualorder");
        db.context().registerBean(ObjectMapper.class,()->new ObjectMapper());
        db.context().registerBean(ManualOrderSources.class,()->sources);
        db.context().register(OrderRepository.class,PromotionRepository.class,PromotionService.class,CreationRequests.class,ManualOrderService.class);
        db.context().registerBean(OrderService.class,()->new OrderService(db.context().getBean(OrderRepository.class),RestClient.builder(),"http://127.0.0.1:1",db.context().getBean(PromotionService.class),db.context().getBean(PlatformTransactionManager.class)));
        db.context().refresh();service=db.context().getBean(ManualOrderService.class);orders=db.context().getBean(OrderRepository.class);
    }
    @AfterAll void close(){if(db!=null)db.close();}
    @BeforeEach void resetSources(){reset(sources);when(sources.lines(anyList())).thenReturn(lines(100000));}
    List<OrderService.ManualLine> lines(int price){return List.of(new OrderService.ManualLine("product","Áo NÉORA","assets/test.jpg","M","Black",2,BigDecimal.valueOf(price),null));}
    ManualOrderController.Draft draft(){return new ManualOrderController.Draft("customer-"+UUID.randomUUID(),"STANDARD",null,List.of(new ManualOrderController.Line("product","M","Black",2)));}
    ManualOrderController.Create input(ManualOrderController.Draft draft){String quote=service.quote("Bearer operator",draft).pricing().quoteFingerprint();return new ManualOrderController.Create(draft,"Người nhận kiểm thử","0900000000","Địa chỉ kiểm thử",quote,"Ghi chú nội bộ");}
    @Test void usesSharedPricingAndNeverConsumesCustomerCart(){
        var request=input(draft());String actor=UUID.randomUUID().toString();var response=service.create(actor,"Bearer operator",UUID.randomUUID(),request);var saved=orders.findById(response.id()).orElseThrow();
        assertThat(saved.total()).isEqualByComparingTo("200000");assertThat(saved.paymentType()).isEqualTo("CASH_ON_DELIVERY");assertThat(saved.status()).isEqualTo(OrderStatus.PENDING);assertThat(saved.inventoryState()).isEqualTo(InventoryState.PENDING);
        assertThat(saved.cartClearedAt()).isNotNull();assertThat(saved.items()).allSatisfy(line->assertThat(line.cartItemId()).isNull());
        assertThat(db.jdbc().queryForObject("SELECT actor_type FROM ordering.order_events WHERE order_id=? ORDER BY sequence LIMIT 1",String.class,response.id())).isEqualTo("ADMIN");
        assertThat(db.jdbc().queryForObject("SELECT note FROM admin.order_notes WHERE order_id=?",String.class,response.id())).isEqualTo("Ghi chú nội bộ");
        assertThat(orders.findByUserIdOrderByCreatedAtDesc(request.draft().customerId())).hasSize(1);
    }
    @Test void concurrentAndOfflineRetriesCreateOneOrder()throws Exception{
        var input=input(draft());String actor=UUID.randomUUID().toString();UUID key=UUID.randomUUID();
        var ids=PostgresTestDatabase.concurrently(IntStream.range(0,4).mapToObj(i->(Callable<String>)()->service.create(actor,"Bearer operator",key,input).id()).toList());assertThat(new HashSet<>(ids)).hasSize(1);
        reset(sources);doThrow(new IllegalStateException("Catalog offline")).when(sources).customer(anyString(),anyString());
        assertThat(service.create(actor,"Bearer operator",key,input).id()).isEqualTo(ids.getFirst());
        var changed=new ManualOrderController.Create(input.draft(),"Tên khác",input.phone(),input.addressLine(),input.quoteFingerprint(),input.note());
        assertThatThrownBy(()->service.create(actor,"Bearer operator",key,changed)).isInstanceOf(ConflictException.class);
    }
    @Test void changedQuoteRollsBackOrderAndRequestReceipt(){
        var input=input(draft());when(sources.lines(anyList())).thenReturn(lines(120000));UUID key=UUID.randomUUID();String actor=UUID.randomUUID().toString();
        assertThatThrownBy(()->service.create(actor,"Bearer operator",key,input)).isInstanceOf(ConflictException.class);
        assertThat(orders.findByUserIdOrderByCreatedAtDesc(input.draft().customerId())).isEmpty();
        assertThat(db.jdbc().queryForObject("SELECT count(*) FROM admin.creation_requests WHERE actor_id=? AND request_key=?",Long.class,actor,key)).isZero();
    }
}
