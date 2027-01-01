package com.neora.payment;

import com.neora.shared.testing.PostgresTestDatabase;
import com.neora.shared.error.ConflictException;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.Callable;
import java.util.stream.IntStream;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@EnabledIfEnvironmentVariable(named="BUSINESS_TEST_DB_URL",matches=".+")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PaymentIntegrationTest {
    private PostgresTestDatabase database;
    private final OrderContextClient orders=mock(OrderContextClient.class);
    private final ObjectMapper json=new ObjectMapper();
    private PaymentService payments;
    private SePayNotifications notifications;
    private final String ipnSecret="sandbox-unit-ipn-secret-not-a-real-credential";
    @BeforeAll void connect(){
        database=new PostgresTestDatabase("payment");
        database.context().registerBean(OrderContextClient.class,()->orders);
        database.context().registerBean(ObjectMapper.class,()->json);
        database.context().registerBean(SePayGateway.class,()->new SePayGateway(true,"TEST_UNIT","spsk_test_unit-only-no-real-account",ipnSecret,"https://unit.example.invalid",json));
        database.context().register(PaymentService.class,SePayNotifications.class);database.context().refresh();
        payments=database.context().getBean(PaymentService.class);notifications=database.context().getBean(SePayNotifications.class);
    }
    @BeforeEach void clear(){database.jdbc().execute("TRUNCATE payment.outbox,payment.webhook_receipts,payment.refunds,payment.attempts,payment.cod_collections,payment.order_context CASCADE");reset(orders);}
    @AfterAll void close(){if(database!=null)database.close();}
    private OrderContextClient.Context order(String method){
        String id="ord_"+UUID.randomUUID().toString().replace("-","").repeat(2);
        var context=new OrderContextClient.Context(id,"user-"+UUID.randomUUID(),new BigDecimal("199000"),"VND",method,method.equals("SEPAY_SANDBOX")?"PENDING":"SHIPPED","RESERVED",method.equals("SEPAY_SANDBOX")?Instant.now().plusSeconds(900):null);
        when(orders.get(id)).thenReturn(context);return context;
    }
    private PaymentService.Checkout checkout(OrderContextClient.Context order){return payments.checkout(order,UUID.randomUUID());}
    private JsonNode ipn(PaymentService.Checkout checkout,String type,String transaction,String amount){
        return json.readTree("""
          {"notification_type":"%s","order":{"id":"provider-order","order_invoice_number":"%s","order_status":"CAPTURED","order_amount":"%s","order_currency":"VND"},
          "transaction":{"id":"%s","transaction_status":"APPROVED","transaction_type":"%s","transaction_amount":"%s","transaction_currency":"VND"}}
          """.formatted(type,checkout.invoice(),amount,transaction,type.equals("ORDER_PAID")?"PAYMENT":"VOID",amount));
    }
    private long count(String table){return database.jdbc().queryForObject("SELECT count(*) FROM payment."+table,Long.class);}
    @Test void concurrentCodRetryCollectsOnce()throws Exception{
        var order=order("CASH_ON_DELIVERY");
        var result=PostgresTestDatabase.concurrently(IntStream.range(0,8).mapToObj(i->(Callable<String>)()->payments.collect(order.orderId(),order.amount(),"courier-proof","admin").status()).toList());
        assertThat(result).containsOnly("COLLECTED");assertThat(count("cod_collections")).isEqualTo(1);assertThat(count("outbox")).isEqualTo(1);
    }
    @Test void differentCodEvidenceDoesNotReplaceOriginal(){
        var order=order("CASH_ON_DELIVERY");var first=payments.collect(order.orderId(),order.amount(),"first","admin");
        assertThatThrownBy(()->payments.collect(order.orderId(),order.amount(),"different","admin")).isInstanceOf(ConflictException.class);
        assertThat(payments.cod(order.orderId())).isEqualTo(first);
    }
    @Test void cancelledCodCannotBeCollected(){
        var original=order("CASH_ON_DELIVERY");when(orders.get(original.orderId())).thenReturn(new OrderContextClient.Context(original.orderId(),original.userId(),original.amount(),"VND","CASH_ON_DELIVERY","CANCELLED","RELEASED",null));
        assertThatThrownBy(()->payments.collect(original.orderId(),original.amount(),"proof","admin")).isInstanceOf(ConflictException.class);
        assertThat(count("outbox")).isZero();
    }
    @Test void concurrentCheckoutKeysShareOneActiveInvoice()throws Exception{
        var order=order("SEPAY_SANDBOX");
        var values=PostgresTestDatabase.concurrently(IntStream.range(0,8).mapToObj(i->(Callable<String>)()->checkout(order).invoice()).toList());
        assertThat(new HashSet<>(values)).hasSize(1);assertThat(count("attempts")).isEqualTo(1);
    }
    @Test void sameCheckoutKeyReplaysSameUrl(){var order=order("SEPAY_SANDBOX");UUID key=UUID.randomUUID();assertThat(payments.checkout(order,key)).isEqualTo(payments.checkout(order,key));}
    @Test void checkoutBeforeStockReservationIsRejected(){
        var original=order("SEPAY_SANDBOX");var pending=new OrderContextClient.Context(original.orderId(),original.userId(),original.amount(),"VND","SEPAY_SANDBOX","PENDING","PENDING",original.expiresAt());
        assertThatThrownBy(()->payments.checkout(pending,UUID.randomUUID())).isInstanceOf(ConflictException.class);assertThat(count("attempts")).isZero();
    }
    @Test void unauthorizedIpnCannotChangePayment(){var attempt=checkout(order("SEPAY_SANDBOX"));assertThatThrownBy(()->notifications.receive("wrong",ipn(attempt,"ORDER_PAID","transaction-1","199000"))).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);assertThat(count("webhook_receipts")).isZero();assertThat(count("outbox")).isZero();}
    @Test void wrongAmountRollsBackEntireNotification(){var attempt=checkout(order("SEPAY_SANDBOX"));assertThatThrownBy(()->notifications.receive(ipnSecret,ipn(attempt,"ORDER_PAID","transaction-1","199001"))).isInstanceOf(ConflictException.class);assertThat(count("webhook_receipts")).isZero();assertThat(count("outbox")).isZero();}
    @Test void parallelDuplicateIpnProducesOneReceiptAndEvent()throws Exception{
        var attempt=checkout(order("SEPAY_SANDBOX"));var payload=ipn(attempt,"ORDER_PAID","transaction-1","199000");
        PostgresTestDatabase.concurrently(IntStream.range(0,8).mapToObj(i->(Callable<Boolean>)()->{notifications.receive(ipnSecret,payload);return true;}).toList());
        assertThat(count("webhook_receipts")).isEqualTo(1);assertThat(count("outbox")).isEqualTo(1);
        assertThat(database.jdbc().queryForObject("SELECT status FROM payment.attempts",String.class)).isEqualTo("SUCCEEDED");
    }
    @Test void lateCaptureRemainsPaidAndCreatesRefundReview(){
        var order=order("SEPAY_SANDBOX");var attempt=checkout(order);
        database.jdbc().update("UPDATE payment.order_context SET expires_at=CURRENT_TIMESTAMP-interval '1 second' WHERE order_id=?",order.orderId());
        notifications.receive(ipnSecret,ipn(attempt,"ORDER_PAID","transaction-1","199000"));
        assertThat(database.jdbc().queryForObject("SELECT status FROM payment.attempts",String.class)).isEqualTo("SUCCEEDED");
        assertThat(database.jdbc().queryForObject("SELECT status FROM payment.refunds",String.class)).isEqualTo("REVIEW_REQUIRED");assertThat(count("outbox")).isEqualTo(1);
    }
    @Test void reversalAndLatePaidNotificationDoNotUndoRefund(){
        var attempt=checkout(order("SEPAY_SANDBOX"));notifications.receive(ipnSecret,ipn(attempt,"ORDER_PAID","transaction-1","199000"));
        notifications.receive(ipnSecret,ipn(attempt,"TRANSACTION_VOID","void-1","199000"));
        notifications.receive(ipnSecret,ipn(attempt,"ORDER_PAID","transaction-1","199000"));
        assertThat(database.jdbc().queryForObject("SELECT status FROM payment.attempts",String.class)).isEqualTo("REFUNDED");
        assertThat(database.jdbc().queryForObject("SELECT status FROM payment.refunds",String.class)).isEqualTo("REFUNDED");assertThat(count("outbox")).isEqualTo(2);
        assertThat(payments.reviewRefund(database.jdbc().queryForObject("SELECT order_id FROM payment.attempts",String.class),"ORDER_CANCELLED")).containsEntry("status","REFUNDED");
    }
    @Test void publicCheckoutDoesNotContainMerchantSecret(){var attempt=checkout(order("SEPAY_SANDBOX"));String token=attempt.checkoutUrl().substring(attempt.checkoutUrl().lastIndexOf('/')+1);var fields=payments.checkoutForm(token);assertThat(fields).containsEntry("order_amount","199000").containsKey("signature");assertThat(fields.toString()).doesNotContain("spsk_test_").doesNotContain(ipnSecret);}
}
