package com.neora.customer.returns;
import com.sun.net.httpserver.HttpServer;
import com.neora.shared.error.NotFoundException;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import static org.assertj.core.api.Assertions.*;
class OrderReturnClientTest {
    @Test void forwardsBearerForOrderAndAuthoritativeDeliveryEvents() throws Exception {
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/api/v1/orders/order",e->{
            assertThat(e.getRequestHeaders().getFirst("Authorization")).isEqualTo("Bearer owner-session");
            String value=e.getRequestURI().getPath().endsWith("/events")?"[{\"toStatus\":\"DELIVERED\",\"occurredAt\":\"2026-12-20T10:00:00Z\"}]":
                    "{\"id\":\"order\",\"status\":\"DELIVERED\",\"subtotal\":100000,\"discount\":0,\"items\":[{\"productId\":\"p\",\"title\":\"Váy\",\"selectedSize\":\"M\",\"selectedColor\":\"Black\",\"quantity\":1,\"unitPrice\":100000}]}";
            byte[] body=value.getBytes(StandardCharsets.UTF_8);e.getResponseHeaders().set("Content-Type","application/json");e.sendResponseHeaders(200,body.length);e.getResponseBody().write(body);e.close();
        });server.start();
        try {
            var client=new OrderReturnClient(RestClient.builder(),"http://127.0.0.1:"+server.getAddress().getPort());
            assertThat(client.getOwned("order","owner-session").deliveredAt()).isEqualTo(Instant.parse("2026-12-20T10:00:00Z"));
            assertThatThrownBy(()->client.getOwned("missing","owner-session")).isInstanceOf(NotFoundException.class);
        } finally {server.stop(0);}
    }
}
