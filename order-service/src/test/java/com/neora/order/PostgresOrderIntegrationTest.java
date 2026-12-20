package com.neora.order;

import com.neora.order.ordering.*;
import com.neora.order.promotion.*;
import com.neora.order.ordering.OrderRepository;
import com.neora.shared.error.ConflictException;
import com.neora.shared.testing.PostgresTestDatabase;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.dao.DuplicateKeyException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "BUSINESS_TEST_DB_URL", matches = ".+")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PostgresOrderIntegrationTest {
    private PostgresTestDatabase database;
    private OrderRepository orders;
    private PromotionRepository promotions;

    @BeforeAll void connect() {
        database = new PostgresTestDatabase("order");
        database.context().register(OrderRepository.class, PromotionRepository.class,com.neora.order.payment.CodPaymentService.class,
                OrderEventRepository.class,com.neora.order.fulfillment.OrderFulfillmentService.class);
        database.context().refresh();
        orders = database.context().getBean(OrderRepository.class);
        promotions = database.context().getBean(PromotionRepository.class);
    }
    @AfterAll void cleanup() { if (database != null) database.close(); }

    @Test void concurrentCheckoutsCannotUseSameCartItem() throws Exception {
        String user = UUID.randomUUID().toString();
        var candidates = List.of(order(user, "cart"), order(user, "cart"));
        var result = PostgresTestDatabase.concurrently(candidates.stream().map(candidate -> (Callable<Boolean>) () -> {
            try { orders.insert(candidate); return true; }
            catch (DuplicateKeyException expected) { return false; }
        }).toList());
        assertThat(result).containsExactlyInAnyOrder(true, false);
        assertThat(orders.findByUserIdOrderByCreatedAtDesc(user)).hasSize(1);
    }

    @Test void cancellationReleasesCartConstraintAndStaleWorkerCannotConfirm() {
        String user = UUID.randomUUID().toString();
        Order original = orders.insert(order(user, "cart"));
        Instant now = Instant.now();
        assertThat(orders.claimInventory(original.id(), "claim", now)).isTrue();
        assertThat(orders.cancel(original.id(), user, now)).isPresent();
        assertThat(orders.confirmInventory(original.id(), "claim", now)).isFalse();
        Order next = orders.insert(order(user, "cart"));
        assertThat(orders.findById(original.id()).orElseThrow().status()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(orders.findById(next.id())).isPresent();
    }

    @Test void expiredLeaseCanBeReclaimedButOldClaimCannotWrite() {
        Order order = orders.insert(order(UUID.randomUUID().toString(), "cart"));
        Instant before = Instant.now().minusSeconds(60);
        assertThat(orders.claimInventory(order.id(), "old", before)).isTrue();
        assertThat(orders.claimInventory(order.id(), "new", Instant.now())).isTrue();
        assertThat(orders.confirmInventory(order.id(), "old", Instant.now())).isFalse();
        assertThat(orders.confirmInventory(order.id(), "new", Instant.now())).isTrue();
        assertThat(orders.findById(order.id()).orElseThrow().inventoryState()).isEqualTo(InventoryState.RESERVED);
    }

    @Test void fastFulfillmentTransitionsPersistAllEventsAndPendingFlags() {
        Order order = confirmed();
        Instant now = Instant.now();
        orders.advance(order.id(), OrderStatus.CONFIRMED, OrderStatus.PROCESSING, null, null, now).orElseThrow();
        orders.advance(order.id(), OrderStatus.PROCESSING, OrderStatus.SHIPPED, "TRACK", "2026-12-20", now.plusSeconds(1)).orElseThrow();
        database.context().getBean(com.neora.order.fulfillment.OrderFulfillmentService.class)
                .advance(order.id(),OrderStatus.DELIVERED,null,null,"test-admin",BigDecimal.TEN,"COLLECT-"+order.id());
        Order saved = orders.findById(order.id()).orElseThrow();
        var events=database.context().getBean(OrderEventRepository.class);
        assertThat(events.history(order.id()).stream()
                .filter(event -> List.of("PROCESSING","SHIPPED","DELIVERED").contains(event.toStatus())))
                .extracting(OrderEventRepository.History::toStatus)
                .containsExactly("PROCESSING", "SHIPPED", "DELIVERED");
        assertThat(saved.trackingNumber()).isEqualTo("TRACK");
        for(int round=0;round<4;round++) {
            for(var claim:events.claimPending()) if(claim.event().orderId().equals(order.id())) events.acknowledge(claim);
        }
        assertThat(database.jdbc().queryForObject("SELECT count(*) FROM ordering.order_events WHERE order_id=? AND publish_required AND published_at IS NULL",Long.class,order.id())).isZero();
    }

    @Test void failedOutboxInsertRollsBackStatusTransition() {
        Order order = confirmed();
        database.jdbc().update("INSERT INTO ordering.order_events (event_id, order_id,sequence,event_type,to_status,actor_type,reason_code,occurred_at,payload,publish_required) VALUES (?, ?,99,'ORDER_PROCESSING','PROCESSING','SYSTEM','TEST',CURRENT_TIMESTAMP,'{}',false)",
                "ORDER_PROCESSING:" + order.id(), order.id());
        assertThatThrownBy(() -> orders.advance(order.id(), OrderStatus.CONFIRMED, OrderStatus.PROCESSING, null, null, Instant.now()))
                .isInstanceOf(DuplicateKeyException.class);
        assertThat(orders.findById(order.id()).orElseThrow().status()).isEqualTo(OrderStatus.CONFIRMED);
    }

    @Test void concurrentPromotionClaimsRespectGlobalAndUserQuotas() throws Exception {
        String code = "PROMO-" + UUID.randomUUID();
        promotions.insert(new Promotion(code, "Test", Promotion.DiscountType.FIXED, BigDecimal.ONE, BigDecimal.ZERO,
                null, null, null, true, 1, 1, 0, Map.of(), Map.of()));
        var winners = PostgresTestDatabase.concurrently(IntStream.range(0, 8).mapToObj(i -> (Callable<String>) () -> {
            String user = "user-" + i;
            claimOrder("order-"+i,user);
            try { promotions.claim(code, user, "order-" + i, Instant.now()); return user; }
            catch (ConflictException expected) { return ""; }
        }).toList());
        assertThat(winners).filteredOn(value -> !value.isEmpty()).hasSize(1);
        var current = promotions.findById(code).orElseThrow();
        String orderId = current.claims().keySet().iterator().next();
        String winner = current.claims().get(orderId).userId();
        assertThat(promotions.claim(code, winner, orderId, Instant.now())).isFalse();
        promotions.release(code, "wrong-user", orderId);
        assertThat(promotions.findById(code).orElseThrow().totalUses()).isEqualTo(1);
        promotions.release(code, winner, orderId);
        promotions.release(code, winner, orderId);
        assertThat(promotions.findById(code).orElseThrow().totalUses()).isZero();
        claimOrder("another-order",winner);
        assertThat(promotions.claim(code, winner, "another-order", Instant.now())).isTrue();
    }

    @Test void perUserPromotionQuotaAppliesEvenWhenGlobalQuotaRemains() {
        String code = "PROMO-" + UUID.randomUUID();
        promotions.insert(new Promotion(code, "Test", Promotion.DiscountType.FIXED, BigDecimal.ONE, BigDecimal.ZERO,
                null, null, null, true, 10, 1, 0, Map.of(), Map.of()));
        claimOrder("first","user"); claimOrder("second","user"); claimOrder("third","another-user");
        promotions.claim(code, "user", "first", Instant.now());
        assertThatThrownBy(() -> promotions.claim(code, "user", "second", Instant.now())).isInstanceOf(ConflictException.class);
        assertThat(promotions.claim(code, "another-user", "third", Instant.now())).isTrue();
    }

    private void claimOrder(String id,String user) {
        Instant now=Instant.now();
        orders.insert(new Order(
            id,
            user,
            OrderStatus.PENDING,
            InventoryState.PENDING,
            List.of(new OrderItem("cart-"+id,"product","Title","image","M","Black",1,BigDecimal.TEN,BigDecimal.TEN)),
            BigDecimal.TEN,
            BigDecimal.ZERO,
            BigDecimal.ZERO,
            BigDecimal.TEN,
            "STANDARD",
            "CASH_ON_DELIVERY",
            "Customer",
            "0908123456",
            "Street",
            "fingerprint",
            null,
            null,
            now,
            now
        ));
    }

    private Order confirmed() {
        Order order = orders.insert(order(UUID.randomUUID().toString(), "cart"));
        orders.claimInventory(order.id(), "claim", Instant.now());
        orders.confirmInventory(order.id(), "claim", Instant.now());
        return orders.findById(order.id()).orElseThrow();
    }

    @Test void deliveryRequiresEvidenceAndConcurrentRetryCollectsOnlyOnce() throws Exception {
        Order order=confirmed();
        orders.advance(order.id(),OrderStatus.CONFIRMED,OrderStatus.PROCESSING,null,null,Instant.now()).orElseThrow();
        orders.advance(order.id(),OrderStatus.PROCESSING,OrderStatus.SHIPPED,"TRACK",null,Instant.now()).orElseThrow();
        var fulfillment=database.context().getBean(com.neora.order.fulfillment.OrderFulfillmentService.class);
        var payments=database.context().getBean(com.neora.order.payment.CodPaymentService.class);
        assertThatThrownBy(() -> fulfillment.advance(order.id(),OrderStatus.DELIVERED,null,null,"admin",null,null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> fulfillment.advance(order.id(),OrderStatus.DELIVERED,null,null,"admin",BigDecimal.ONE,"REF"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(orders.findById(order.id()).orElseThrow().status()).isEqualTo(OrderStatus.SHIPPED);
        var result=PostgresTestDatabase.<OrderResponse>concurrently(List.of(
                () -> fulfillment.advance(order.id(),OrderStatus.DELIVERED,null,null,"admin",BigDecimal.TEN,"REF"),
                () -> fulfillment.advance(order.id(),OrderStatus.DELIVERED,null,null,"admin",BigDecimal.TEN,"REF")));
        assertThat(result).allMatch(saved -> saved.status()==OrderStatus.DELIVERED);
        assertThat(payments.get(order.id()).amountCollected()).isEqualByComparingTo(BigDecimal.TEN);
        assertThat(payments.get(order.id()).legacyUnverified()).isFalse();
        assertThat(database.jdbc().queryForObject("SELECT count(*) FROM ordering.order_events WHERE order_id=? AND to_status='DELIVERED'",Long.class,order.id())).isEqualTo(1);
    }

    @Test void failedOrderTransactionRollsBackCouponCounterAndClaim() {
        String code="ROLLBACK-"+UUID.randomUUID();
        promotions.insert(new Promotion(code,"Test",Promotion.DiscountType.FIXED,BigDecimal.ONE,BigDecimal.ZERO,
                null,null,null,true,10,1,0,Map.of(),Map.of()));
        String id=UUID.randomUUID().toString();
        var transaction=new org.springframework.transaction.support.TransactionTemplate(
                database.context().getBean(org.springframework.transaction.PlatformTransactionManager.class));
        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
            claimOrder(id,"rollback-user"); promotions.claim(code,"rollback-user",id,Instant.now());
            throw new IllegalStateException("lost request");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(orders.findById(id)).isEmpty();
        assertThat(promotions.findById(code).orElseThrow().totalUses()).isZero();
        assertThat(promotions.findById(code).orElseThrow().claims()).isEmpty();
    }

    @Test void eventLeasePreventsOvertakingAndStaleAcknowledgement() {
        Order order=confirmed();
        orders.advance(order.id(),OrderStatus.CONFIRMED,OrderStatus.PROCESSING,null,null,Instant.now()).orElseThrow();
        var events=database.context().getBean(OrderEventRepository.class);
        var first=events.claimPending().stream().filter(claim -> claim.event().orderId().equals(order.id())).findFirst().orElseThrow();
        assertThat(first.event().status()).isEqualTo("CONFIRMED");
        assertThat(events.claimPending()).noneMatch(claim -> claim.event().orderId().equals(order.id()));
        database.jdbc().update("UPDATE ordering.order_events SET claimed_until=CURRENT_TIMESTAMP-interval '1 second' WHERE event_id=?",first.event().eventId());
        var second=events.claimPending().stream().filter(claim -> claim.event().orderId().equals(order.id())).findFirst().orElseThrow();
        events.acknowledge(first);
        assertThat(database.jdbc().queryForObject("SELECT published_at IS NULL FROM ordering.order_events WHERE event_id=?",Boolean.class,first.event().eventId())).isTrue();
        events.acknowledge(second);
        var next=events.claimPending().stream().filter(claim -> claim.event().orderId().equals(order.id())).findFirst().orElseThrow();
        assertThat(next.event().status()).isEqualTo("PROCESSING");
    }

    @Test void aNewCartRevisionCanBePurchasedButSameRevisionCannot() {
        String user=UUID.randomUUID().toString();
        Order first=orders.insert(order(user,"same-cart"));
        Order template=order(user,"same-cart");
        var item=template.items().getFirst();
        Order newer=new Order(
            template.id(),
            template.userId(),
            template.status(),
            template.inventoryState(),
            List.of(new OrderItem(item.cartItemId(),item.productId(),item.title(),item.imagePath(),item.selectedSize(),item.selectedColor(),
                        item.quantity(),item.unitPrice(),item.subtotal(),item.flashSaleId(),1)),
            template.subtotal(),
            template.shippingFee(),
            template.discount(),
            template.total(),
            template.shippingType(),
            template.paymentType(),
            template.recipientName(),
            template.phone(),
            template.addressLine(),
            template.requestFingerprint(),
            null,
            null,
            template.createdAt(),
            template.updatedAt()
        );
        assertThat(orders.insert(newer).id()).isNotEqualTo(first.id());
        assertThatThrownBy(() -> orders.insert(order(user,"same-cart"))).isInstanceOf(DuplicateKeyException.class);
    }

    @Test void concurrentSameKeyWithLastCouponUseReturnsSameOrderToBothCallers() throws Exception {
        String code=("SAMEKEY"+UUID.randomUUID().toString().substring(0,8)).toUpperCase(java.util.Locale.ROOT);
        promotions.insert(new Promotion(code,"Test",Promotion.DiscountType.FIXED,BigDecimal.ONE,BigDecimal.ZERO,
                null,null,null,true,1,1,0,Map.of(),Map.of()));
        var builder=org.springframework.web.client.RestClient.builder();
        var server=org.springframework.test.web.client.MockRestServiceServer.bindTo(builder).build();
        var barrier=new java.util.concurrent.CyclicBarrier(2);
        server.expect(org.springframework.test.web.client.ExpectedCount.times(2),
                org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo("http://cart/api/v1/cart"))
                .andRespond(request -> {
                    try { barrier.await(10,java.util.concurrent.TimeUnit.SECONDS); }
                    catch(Exception failure) { throw new java.io.IOException(failure); }
                    return org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess("""
                            {"items":[{"id":"cart-last-coupon","product":{"id":"p","price":100},"selectedSize":"M","selectedColor":"Black","quantity":1,"revision":0}]}
                            """,org.springframework.http.MediaType.APPLICATION_JSON).createResponse(request);
                });
        var service=new OrderService(orders,builder,"http://cart",new PromotionService(promotions,orders),
                database.context().getBean(org.springframework.transaction.PlatformTransactionManager.class));
        String user="same-key-"+UUID.randomUUID();
        var request=new CreateOrderRequest("STANDARD","CASH_ON_DELIVERY","Customer","0908123456","Street",code,
                List.of(new CreateOrderRequest.ExpectedCartItem("cart-last-coupon",1,0L)));
        var result=PostgresTestDatabase.<OrderResponse>concurrently(List.of(
                () -> service.create(user,"jwt","same-coupon-checkout",request),
                () -> service.create(user,"jwt","same-coupon-checkout",request)));
        assertThat(result.get(0).id()).isEqualTo(result.get(1).id());
        assertThat(promotions.findById(code).orElseThrow().totalUses()).isEqualTo(1);
        assertThat(orders.findByUserIdOrderByCreatedAtDesc(user)).hasSize(1);
        server.verify();
    }
    private Order order(String user, String cart) {
        Instant now = Instant.now();
        var item = new OrderItem(cart, "product", "Đầm", "image", "M", "Black", 1, BigDecimal.TEN, BigDecimal.TEN);
        return new Order(
            UUID.randomUUID().toString(),
            user,
            OrderStatus.PENDING,
            InventoryState.PENDING,
            List.of(item),
            BigDecimal.TEN,
            BigDecimal.ZERO,
            BigDecimal.ZERO,
            BigDecimal.TEN,
            "STANDARD",
            "CASH_ON_DELIVERY",
            "Customer",
            "0908123456",
            "Street",
            "fingerprint",
            null,
            null,
            now,
            now
        );
    }
}
