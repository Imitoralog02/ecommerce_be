package com.neora.order.payment;

import com.neora.order.ordering.*;
import com.neora.order.ordering.Order;
import com.neora.shared.testing.PostgresTestDatabase;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withNoContent;

@EnabledIfEnvironmentVariable(named="BUSINESS_TEST_DB_URL",matches=".+")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class OnlinePaymentCoordinatorTest {
    private PostgresTestDatabase database;
    private OrderRepository orders;
    private OnlinePaymentCoordinator coordinator;
    private final OrderPaymentClient payments=mock(OrderPaymentClient.class);
    private final ObjectMapper json=new ObjectMapper();
    private MockRestServiceServer inventory;
    private final UUID attempt=UUID.randomUUID();
    @BeforeAll void connect(){
        database=new PostgresTestDatabase("onlineorder");
        var builder=RestClient.builder();inventory=MockRestServiceServer.bindTo(builder).build();
        database.context().register(OrderRepository.class);
        database.context().registerBean(OnlinePaymentCoordinator.class,()->new OnlinePaymentCoordinator(database.jdbc(),database.context().getBean(OrderRepository.class),payments,builder,"http://inventory","fixture-key",json));
        database.context().refresh();orders=database.context().getBean(OrderRepository.class);coordinator=database.context().getBean(OnlinePaymentCoordinator.class);
    }
    @AfterAll void close(){if(database!=null)database.close();}
    @BeforeEach void resetMocks(){reset(payments);inventory.reset();}
    private Order reserved(){
        return reserved("SEPAY_SANDBOX");
    }
    private Order reserved(String method){
        Instant now=Instant.now();String id="ord_"+UUID.randomUUID().toString().replace("-","").repeat(2);
        var item=new OrderItem("cart-"+id,"product","Product","image","M","Black",1,new BigDecimal("199000"),new BigDecimal("199000"));
        var order=orders.insert(new Order(id,"user-"+id,OrderStatus.PENDING,InventoryState.PENDING,List.of(item),new BigDecimal("199000"),BigDecimal.ZERO,BigDecimal.ZERO,new BigDecimal("199000"),"STANDARD",method,"Customer","0908123456","Street","fingerprint",null,null,now,now));
        assertThat(orders.claimInventory(id,"claim",now)).isTrue();assertThat(orders.confirmInventory(id,"claim",now)).isTrue();
        assertThat(orders.findById(id).orElseThrow().status()).isEqualTo(OrderStatus.PENDING);
        when(payments.status(id)).thenReturn(json.readTree("{\"attempts\":[{\"id\":\""+attempt+"\",\"status\":\"SUCCEEDED\"}]}"));
        return order;
    }
    private String event(Order order,String type){return json.writeValueAsString(Map.of("eventId",UUID.randomUUID(),"orderId",order.id(),"type",type,"amount",order.total(),"currency","VND"));}
    private void expectConfirmation(Order order){inventory.expect(requestTo("http://inventory/internal/inventory/reservations/"+order.id()+"/confirm")).andExpect(header("X-Internal-Api-Key","fixture-key")).andRespond(withNoContent());}
    @Test void productionStaysPendingUntilVerifiedPaymentAndNeverCreatesCodCollection(){
        var order=reserved("SEPAY");
        assertThat(orders.paymentDeadline(order.id())).isAfter(Instant.now());
        expectConfirmation(order);coordinator.accept(event(order,"PAYMENT_SUCCEEDED"));
        assertThat(orders.findById(order.id()).orElseThrow().status()).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(database.jdbc().queryForObject("SELECT count(*) FROM payment.cod_collections WHERE order_id=?",Long.class,order.id())).isZero();
        var cod=mock(CodPaymentService.class);
        var fulfillment=new com.neora.order.fulfillment.OrderFulfillmentService(orders,cod);
        fulfillment.advance(order.id(),OrderStatus.PROCESSING,null,null);
        fulfillment.advance(order.id(),OrderStatus.SHIPPED,"live-shipment-fixture",null);
        fulfillment.advance(order.id(),OrderStatus.DELIVERED,null,null);
        assertThat(orders.findById(order.id()).orElseThrow().status()).isEqualTo(OrderStatus.DELIVERED);
        verifyNoInteractions(cod);
        inventory.verify();
    }
    @Test void paidEventConfirmsHeldStockAndReplayDoesNotRepeatIt(){
        var order=reserved();expectConfirmation(order);String event=event(order,"PAYMENT_SUCCEEDED");coordinator.accept(event);coordinator.accept(event);
        assertThat(orders.findById(order.id()).orElseThrow().status()).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(database.jdbc().queryForObject("SELECT status FROM payment.online_status WHERE order_id=?",String.class,order.id())).isEqualTo("PAID");
        assertThat(database.jdbc().queryForObject("SELECT count(*) FROM payment.cod_collections WHERE order_id=?",Long.class,order.id())).isZero();
        inventory.verify();verify(payments,never()).refundReview(anyString(),anyString());
    }
    @Test void newPaidEventAfterDeadlineDoesNotRefundAnAlreadyConfirmedOrder(){
        var order=reserved();expectConfirmation(order);coordinator.accept(event(order,"PAYMENT_SUCCEEDED"));
        database.jdbc().update("UPDATE ordering.orders SET payment_expires_at=CURRENT_TIMESTAMP-interval '1 second' WHERE id=?",order.id());
        coordinator.accept(event(order,"PAYMENT_SUCCEEDED"));inventory.verify();verify(payments,never()).refundReview(anyString(),anyString());
        assertThat(orders.findById(order.id()).orElseThrow().status()).isEqualTo(OrderStatus.CONFIRMED);
    }
    @Test void lateCaptureRequestsReviewAndExpiryCancelsWithoutConfirmingStock(){
        var order=reserved();database.jdbc().update("UPDATE ordering.orders SET payment_expires_at=CURRENT_TIMESTAMP-interval '1 second' WHERE id=?",order.id());
        coordinator.accept(event(order,"PAYMENT_SUCCEEDED"));verify(payments).refundReview(order.id(),"PAYMENT_AFTER_DEADLINE");coordinator.expire();
        var saved=orders.findById(order.id()).orElseThrow();assertThat(saved.status()).isEqualTo(OrderStatus.CANCELLED);assertThat(saved.inventoryState()).isEqualTo(InventoryState.RELEASE_PENDING);inventory.verify();
    }
    @Test void wrongAmountRollsBackInboxBeforeAnyStockChange(){
        var order=reserved();String bad=event(order,"PAYMENT_SUCCEEDED").replace("199000","199001");
        assertThatThrownBy(()->coordinator.accept(bad)).isInstanceOf(IllegalArgumentException.class);
        assertThat(database.jdbc().queryForObject("SELECT count(*) FROM payment.event_receipts WHERE order_id=?",Long.class,order.id())).isZero();
        assertThat(orders.findById(order.id()).orElseThrow().status()).isEqualTo(OrderStatus.PENDING);verifyNoInteractions(payments);inventory.verify();
    }
    @Test void authenticatedReversalCancelsConfirmedOrderAndSchedulesRelease(){
        var order=reserved();expectConfirmation(order);coordinator.accept(event(order,"PAYMENT_SUCCEEDED"));
        when(payments.status(order.id())).thenReturn(json.readTree("{\"attempts\":[{\"status\":\"REFUNDED\"}]}"));coordinator.accept(event(order,"PAYMENT_REFUNDED"));
        var saved=orders.findById(order.id()).orElseThrow();assertThat(saved.status()).isEqualTo(OrderStatus.CANCELLED);assertThat(saved.inventoryState()).isEqualTo(InventoryState.RELEASE_PENDING);
        assertThat(database.jdbc().queryForObject("SELECT status FROM payment.online_status WHERE order_id=?",String.class,order.id())).isEqualTo("REFUNDED");inventory.verify();
    }
}
