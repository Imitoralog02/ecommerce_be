package com.neora.customer.returns;
import com.neora.shared.error.ConflictException;
import com.neora.customer.wishlist.*;
import org.junit.jupiter.api.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
class ReturnServiceTest {
    OrderReturnClient orders=mock(OrderReturnClient.class);
    ReturnRepository requests=mock(ReturnRepository.class);
    CatalogClient catalog=mock(CatalogClient.class);
    Instant now=Instant.parse("2026-12-22T10:00:00Z");
    ReturnService service=new ReturnService(orders,requests,catalog,Clock.fixed(now,ZoneOffset.UTC));
    ReturnRequest body(List<ReturnRequest.Item> items) {return new ReturnRequest("order",items,ReturnRequest.Reason.SIZE,ReturnRequest.Solution.REFUND,"Ghi chú",List.of());}
    ReturnRequest.Item line(int quantity) {return new ReturnRequest.Item("p","M","Đen",quantity,null);}
    OrderReturnClient.Verified order(String status,Instant delivered) {return new OrderReturnClient.Verified(new OrderReturnClient.Purchase("order",status,List.of(new OrderReturnClient.Item("p","Váy","M","Đen",2,new BigDecimal("100001"))),new BigDecimal("200002"),new BigDecimal("20001")),delivered);}
    @BeforeEach void setup() { when(requests.replay(anyString(),any(),any())).thenReturn(Optional.empty()); }
    @Test void verifiesOwnedDeliveredVariantAndProratesOnlyGoodsAfterDiscount() {
        when(orders.getOwned("order","bearer")).thenReturn(order("DELIVERED",now.minusSeconds(100)));
        service.create("user","bearer",UUID.randomUUID(),body(List.of(line(1))));
        verify(requests).create(eq("user"),any(),any(),any(),any(),eq(new BigDecimal("90000")));
    }
    @Test void rejectsUndeliveredMissingDeliveryFutureAndExactThirtyDayBoundary() {
        for(var owned:List.of(order("SHIPPED",null),order("DELIVERED",null),order("DELIVERED",now.plusSeconds(1)),order("DELIVERED",now.minus(Duration.ofDays(30))))) {
            when(orders.getOwned("order","bearer")).thenReturn(owned);
            assertThatThrownBy(()->service.create("user","bearer",UUID.randomUUID(),body(List.of(line(1))))).isInstanceOf(ConflictException.class);
        }
        verify(requests,never()).create(any(),any(),any(),any(),any(),any());
    }
    @Test void retryCanRecoverAfterWindowOrOrderDependencyOutage() {
        var existing=mock(ReturnResponse.class); when(requests.replay(any(),any(),any())).thenReturn(Optional.of(existing));
        assertThat(service.create("user","bearer",UUID.randomUUID(),body(List.of(line(1))))).isSameAs(existing);
        verifyNoInteractions(orders);
    }
    @Test void rejectsWrongVariantExcessQuantityAndDuplicateLines() {
        when(orders.getOwned("order","bearer")).thenReturn(order("DELIVERED",now.minusSeconds(1)));
        for(var items:List.of(List.of(new ReturnRequest.Item("p","L","Đen",1,null)),List.of(line(3)),List.of(line(1),line(1)))) {
            assertThatThrownBy(()->service.create("user","bearer",UUID.randomUUID(),body(items))).isInstanceOf(ReturnException.class);
        }
        verify(requests,never()).create(any(),any(),any(),any(),any(),any());
    }
    @Test void eligibilityUsesRemainingAuthoritativeQuantities() {
        when(orders.getOwned("order","bearer")).thenReturn(order("DELIVERED",now.minusSeconds(1)));
        when(requests.used("user","order","p","M","Đen")).thenReturn(2);
        assertThat(service.eligibility("user","bearer","order").eligible()).isFalse();
        when(requests.used("user","order","p","M","Đen")).thenReturn(1);
        var result=service.eligibility("user","bearer","order");assertThat(result.eligible()).isTrue();assertThat(result.items().getFirst().remainingQuantity()).isEqualTo(1);
    }
    @Test void reasonEvidenceAndExchangeTargetsRequireValidInput() {
        UUID image=UUID.randomUUID();
        var duplicate=new ReturnRequest("order",List.of(line(1)),ReturnRequest.Reason.OTHER,ReturnRequest.Solution.REFUND,"abc",List.of(image,image));
        assertThatThrownBy(()->service.create("u","b",UUID.randomUUID(),duplicate)).isInstanceOf(ReturnException.class);
        var missing=new ReturnRequest("order",List.of(line(1)),ReturnRequest.Reason.SIZE,ReturnRequest.Solution.EXCHANGE,"",List.of());
        assertThatThrownBy(()->service.create("u","b",UUID.randomUUID(),missing)).isInstanceOf(ReturnException.class);
        verifyNoInteractions(orders);
    }
    @Test void exchangeSizeMustExistInCatalogWithoutReservingStock() {
        when(orders.getOwned("order","bearer")).thenReturn(order("DELIVERED",now.minusSeconds(1)));
        var product=mock(CatalogProductResponse.class);when(catalog.getProduct("p")).thenReturn(product);when(product.availableSizes()).thenReturn(List.of("M","L"));
        var valid=new ReturnRequest("order",List.of(new ReturnRequest.Item("p","M","Đen",1,"L")),ReturnRequest.Reason.SIZE,ReturnRequest.Solution.EXCHANGE,"",List.of());
        service.create("user","bearer",UUID.randomUUID(),valid);
        verify(requests).create(eq("user"),any(),any(),any(),any(),any());
        var invalid=new ReturnRequest("order",List.of(new ReturnRequest.Item("p","M","Đen",1,"ZZZ")),ReturnRequest.Reason.SIZE,ReturnRequest.Solution.EXCHANGE,"",List.of());
        assertThatThrownBy(()->service.create("user","bearer",UUID.randomUUID(),invalid)).isInstanceOf(ReturnException.class);
    }
}
