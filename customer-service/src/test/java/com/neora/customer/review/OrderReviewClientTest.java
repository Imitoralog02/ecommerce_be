package com.neora.customer.review;

import com.sun.net.httpserver.HttpServer;
import com.neora.shared.error.NotFoundException;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import static org.assertj.core.api.Assertions.*;

class OrderReviewClientTest {
    @Test void forwardsTheCustomersBearerAndReadsOnlyTheOwnedOrderContract() throws Exception {
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/api/v1/orders/order",exchange->{
            assertThat(exchange.getRequestHeaders().getFirst("Authorization")).isEqualTo("Bearer customer-session");
            byte[] body="{\"id\":\"order\",\"status\":\"DELIVERED\",\"items\":[{\"productId\":\"p\",\"selectedSize\":\"M\",\"selectedColor\":\"Black\"}]}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type","application/json"); exchange.sendResponseHeaders(200,body.length);exchange.getResponseBody().write(body);exchange.close();
        });
        server.start();
        try {
            var client=new OrderReviewClient(RestClient.builder(),"http://127.0.0.1:"+server.getAddress().getPort());
            assertThat(client.getOwnedOrder("order","customer-session").items().getFirst().productId()).isEqualTo("p");
            assertThatThrownBy(()->client.getOwnedOrder("missing","customer-session")).isInstanceOf(NotFoundException.class);
        } finally {server.stop(0);}
    }
}
