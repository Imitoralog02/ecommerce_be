package com.neora.gateway.filter;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.*;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import static org.assertj.core.api.Assertions.*;
class ReviewProxyTest {
    @Test void nestedProductReviewAndPublishedImagePathsGoToCustomerNotCatalog() throws Exception {
        var customer=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        customer.createContext("/",exchange->{
            var body=exchange.getRequestURI().getPath().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type","application/json");
            exchange.getResponseHeaders().set("Cache-Control","no-store");
            exchange.sendResponseHeaders(200,body.length);exchange.getResponseBody().write(body);exchange.close();
        });
        customer.start();
        try {
            var filter=new AuthHeaderFilter("http://unused","http://unused","http://unused","http://unused","http://unused","http://127.0.0.1:"+customer.getAddress().getPort());
            for(String path:new String[]{"/api/v1/products/p/reviews","/api/v1/reviews/id/helpful","/api/v1/reviews/id/images/photo"}) {
                var response=new MockHttpServletResponse();
                filter.doFilter(new MockHttpServletRequest("GET",path),response,(r,s)->{throw new AssertionError("Unexpected route");});
                assertThat(response.getStatus()).isEqualTo(200);assertThat(response.getContentAsString()).isEqualTo(path);
            }
        } finally {customer.stop(0);}
    }
}
