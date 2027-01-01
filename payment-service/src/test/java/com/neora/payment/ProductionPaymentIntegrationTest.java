package com.neora.payment;

import com.neora.shared.testing.PostgresTestDatabase;
import com.neora.shared.error.ConflictException;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Uses isolated PostgreSQL and fictional credentials; never contacts a payment provider. */
@EnabledIfEnvironmentVariable(named="BUSINESS_TEST_DB_URL",matches=".+")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ProductionPaymentIntegrationTest {
    private PostgresTestDatabase database;
    private final OrderContextClient orders=mock(OrderContextClient.class);
    private final ObjectMapper json=new ObjectMapper();
    private final String sandboxIpn="sandbox-fixture-ipn-key-with-32-characters";
    private final String liveIpn="production-fixture-ipn-key-with-32-characters";
    private PaymentService payments;
    private SePayNotifications notifications;
    @BeforeAll void connect(){
        database=new PostgresTestDatabase("livepayment");
        database.context().registerBean(OrderContextClient.class,()->orders);
        database.context().registerBean(ObjectMapper.class,()->json);
        database.context().registerBean(SePayGateway.class,()->new SePayGateway(true,"production","TEST","spsk_test_fixture",sandboxIpn,"LIVE","spsk_live_fixture",liveIpn,"https://unit.example.invalid",json));
        database.context().register(PaymentService.class,SePayNotifications.class);database.context().refresh();
        payments=database.context().getBean(PaymentService.class);notifications=database.context().getBean(SePayNotifications.class);
    }
    @BeforeEach void clear(){database.jdbc().execute("TRUNCATE payment.outbox,payment.webhook_receipts,payment.refunds,payment.attempts,payment.cod_collections,payment.order_context CASCADE");reset(orders);}
    @AfterAll void close(){if(database!=null)database.close();}
    private OrderContextClient.Context order(String method){
        String id="ord_"+UUID.randomUUID().toString().replace("-","").repeat(2);
        var context=new OrderContextClient.Context(id,"user-"+id,new BigDecimal("199000"),"VND",method,SePayGateway.online(method)?"PENDING":"SHIPPED","RESERVED",SePayGateway.online(method)?Instant.now().plusSeconds(900):null);
        when(orders.get(id)).thenReturn(context);return context;
    }
    private PaymentService.Checkout checkout(){return payments.checkout(order("SEPAY"),UUID.randomUUID());}
    private JsonNode paid(String invoice,String transaction){return json.readTree("""
        {"notification_type":"ORDER_PAID","order":{"id":"provider-order","order_invoice_number":"%s","order_status":"CAPTURED","order_amount":"199000","order_currency":"VND"},
        "transaction":{"id":"%s","transaction_status":"APPROVED","transaction_type":"PAYMENT","transaction_amount":"199000","transaction_currency":"VND"}}
        """.formatted(invoice,transaction));}
    @Test void productionCheckoutPersistsRealmAndReplayReturnsSameAttempt(){
        var order=order("SEPAY");UUID key=UUID.randomUUID();var first=payments.checkout(order,key);
        assertThat(payments.checkout(order,key)).isEqualTo(first);
        assertThat(database.jdbc().queryForObject("SELECT environment FROM payment.attempts",String.class)).isEqualTo("PRODUCTION");
        String token=first.checkoutUrl().substring(first.checkoutUrl().lastIndexOf('/')+1);
        assertThat(payments.checkoutForm(token)).containsEntry("merchant","LIVE");
        assertThat(payments.checkoutEnvironment(token)).isEqualTo(SePayGateway.Environment.PRODUCTION);
    }
    @Test void sandboxCredentialCannotConfirmProductionAndValidProductionIpnIsIdempotent(){
        var attempt=checkout();var payload=paid(attempt.invoice(),"transaction-1");
        assertThatThrownBy(()->notifications.receive(sandboxIpn,payload)).isInstanceOf(ConflictException.class);
        assertThat(database.jdbc().queryForObject("SELECT count(*) FROM payment.webhook_receipts",Long.class)).isZero();
        assertThat(database.jdbc().queryForObject("SELECT status FROM payment.attempts",String.class)).isEqualTo("PENDING");
        notifications.receive(liveIpn,payload);notifications.receive(liveIpn,payload);
        assertThat(database.jdbc().queryForObject("SELECT status FROM payment.attempts",String.class)).isEqualTo("SUCCEEDED");
        assertThat(database.jdbc().queryForObject("SELECT count(*) FROM payment.outbox",Long.class)).isEqualTo(1);
    }
    @Test void historicSandboxAndLiveTransactionIdsMayCoincideWithoutCrossRealmDedup(){
        var old=order("SEPAY_SANDBOX");payments.register(old);UUID id=UUID.randomUUID();String invoice="pay_"+id.toString().replace("-","");
        database.jdbc().update("INSERT INTO payment.attempts(id,order_id,request_key,invoice,checkout_token,amount,status,expires_at,environment) VALUES(?,?,?,?,?,199000,'PENDING',CURRENT_TIMESTAMP+interval '15 minutes','SANDBOX')",id,old.orderId(),UUID.randomUUID(),invoice,"a".repeat(64));
        notifications.receive(sandboxIpn,paid(invoice,"shared-transaction"));
        var current=checkout();notifications.receive(liveIpn,paid(current.invoice(),"shared-transaction"));
        assertThat(database.jdbc().queryForList("SELECT DISTINCT environment FROM payment.webhook_receipts",String.class)).containsExactlyInAnyOrder("SANDBOX","PRODUCTION");
        assertThat(database.jdbc().queryForObject("SELECT count(*) FROM payment.attempts WHERE status='SUCCEEDED'",Long.class)).isEqualTo(2);
    }
    @Test void codStillCollectsAndSandboxCannotCreateNewCheckoutInProduction(){
        var cod=order("CASH_ON_DELIVERY");assertThat(payments.collect(cod.orderId(),cod.amount(),"courier-proof","admin").status()).isEqualTo("COLLECTED");
        assertThatThrownBy(()->payments.checkout(order("SEPAY_SANDBOX"),UUID.randomUUID())).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
    }
}
