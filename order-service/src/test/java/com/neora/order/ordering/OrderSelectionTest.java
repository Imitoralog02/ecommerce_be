package com.neora.order.ordering;

import com.neora.shared.error.ConflictException;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import java.util.List;
import java.util.Optional;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class OrderSelectionTest {
    private static final String CART="""
        {"items":[
          {"id":"selected","product":{"id":"p1","title":"Selected","price":100},"selectedSize":"M","selectedColor":"Black","quantity":2,"revision":7,"available":true},
          {"id":"not-selected","product":null,"selectedSize":"L","selectedColor":"White","quantity":1,"revision":3,"available":false}
        ]}
        """;

    @Test void quotesAndOrdersOnlySelectedRowsEvenWhenOthersAreUnavailable() {
        var repository=mock(OrderRepository.class);
        var builder=RestClient.builder();
        var server=MockRestServiceServer.bindTo(builder).build();
        var service=new OrderService(repository,builder,"http://cart");
        server.expect(requestTo("http://cart/api/v1/cart")).andRespond(withSuccess(CART,MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://cart/api/v1/cart")).andRespond(withSuccess(CART,MediaType.APPLICATION_JSON));
        when(repository.findById(anyString())).thenReturn(Optional.empty());
        when(repository.insert(any(Order.class))).thenAnswer(call -> call.getArgument(0));
        var quote=service.quote("user","jwt",new OrderQuoteRequest("STANDARD",null,List.of("selected")));
        assertThat(quote.subtotal()).isEqualByComparingTo("200");
        var request=new CreateOrderRequest("STANDARD","CASH_ON_DELIVERY","Customer","0908123456","Address",null,
                List.of(new CreateOrderRequest.ExpectedCartItem("selected",2,7L)),quote.quoteFingerprint(),List.of("selected"));
        var order=service.create("user","jwt","selection-order-1",request);
        assertThat(order.items()).hasSize(1);
        assertThat(order.items().getFirst().cartItemId()).isEqualTo("selected");
        assertThat(order.subtotal()).isEqualByComparingTo("200");
        server.verify(); // Only reads cart; removal is driven by purchased lines.
    }

    @Test void missingSelectedRowRequiresReconfirmationInsteadOfBuyingOtherRows() {
        var repository=mock(OrderRepository.class);
        var builder=RestClient.builder();
        var server=MockRestServiceServer.bindTo(builder).build();
        var service=new OrderService(repository,builder,"http://cart");
        server.expect(requestTo("http://cart/api/v1/cart")).andRespond(withSuccess(CART,MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> service.quote("user","jwt",new OrderQuoteRequest("STANDARD",null,List.of("removed"))))
                .isInstanceOf(ConflictException.class);
        verify(repository,never()).insert(any());
    }

    @Test void emptyOrRepeatedSelectionCannotFallBackToBuyingTheWholeCart() {
        for(var ids:List.of(List.<String>of(),List.of("selected","selected"))) {
            var builder=RestClient.builder();
            var server=MockRestServiceServer.bindTo(builder).build();
            var service=new OrderService(mock(OrderRepository.class),builder,"http://cart");
            server.expect(requestTo("http://cart/api/v1/cart")).andRespond(withSuccess(CART,MediaType.APPLICATION_JSON));
            assertThatThrownBy(() -> service.quote("user","jwt",new OrderQuoteRequest("STANDARD",null,ids)))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test void selectionParticipatesInIdempotencyAndItsOrderDoesNotMatter() {
        var first=new CreateOrderRequest("STANDARD","CASH_ON_DELIVERY","Customer","0908123456","Address",null,null,null,List.of("a","b"));
        var reordered=new CreateOrderRequest("STANDARD","CASH_ON_DELIVERY","Customer","0908123456","Address",null,null,null,List.of("b","a"));
        var changed=new CreateOrderRequest("STANDARD","CASH_ON_DELIVERY","Customer","0908123456","Address",null,null,null,List.of("a"));
        assertThat(OrderIdempotency.fingerprint(first)).isEqualTo(OrderIdempotency.fingerprint(reordered));
        assertThat(OrderIdempotency.fingerprint(first)).isNotEqualTo(OrderIdempotency.fingerprint(changed));
    }
}
