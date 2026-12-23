package com.neora.gateway.filter;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.*;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import static org.assertj.core.api.Assertions.*;

class MediaProxyTest {
    @Test void mediaMultipartAndBinaryResponsesPassThroughCustomerRoute() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        byte[] body = "--sample\r\nContent-Disposition: form-data; name=purpose\r\n\r\nREVIEW\r\n--sample--\r\n".getBytes(StandardCharsets.UTF_8);
        server.createContext("/api/v1/media/images", exchange -> {
            assertThat(exchange.getRequestHeaders().getFirst("Authorization")).isEqualTo("Bearer test-session");
            assertThat(exchange.getRequestHeaders().getFirst("Content-Type")).isEqualTo("multipart/form-data; boundary=sample");
            assertThat(exchange.getRequestBody().readAllBytes()).isEqualTo(body);
            exchange.getResponseHeaders().set("Content-Type","image/jpeg");
            exchange.getResponseHeaders().set("Cache-Control","no-store");
            exchange.getResponseHeaders().set("X-Content-Type-Options","nosniff");
            exchange.sendResponseHeaders(200,3); exchange.getResponseBody().write(new byte[]{1,2,3}); exchange.close();
        });
        server.start();
        try {
            String upstream = "http://127.0.0.1:"+server.getAddress().getPort();
            var filter = new AuthHeaderFilter(upstream,upstream,upstream,upstream,upstream,upstream);
            var request = new MockHttpServletRequest("POST","/api/v1/media/images");
            request.setContentType("multipart/form-data; boundary=sample"); request.setContent(body);
            request.addHeader("Authorization","Bearer test-session");
            var response = new MockHttpServletResponse();
            filter.doFilter(request,response,(r,s)->{throw new AssertionError("Unexpected local handler");});
            assertThat(response.getStatus()).isEqualTo(200);
            assertThat(response.getContentAsByteArray()).isEqualTo(new byte[]{1,2,3});
            assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
            assertThat(response.getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
        } finally { server.stop(0); }
    }
    @Test void mediaBodyIsBoundedAndSimilarUnknownPrefixDoesNotRoute() throws Exception {
        var filter = new AuthHeaderFilter("http://unused","http://unused","http://unused","http://unused","http://unused","http://unused");
        var oversized = new MockHttpServletRequest("POST","/api/v1/media/images");
        oversized.setContent(new byte[10*1024*1024+1]);
        var response = new MockHttpServletResponse();
        filter.doFilter(oversized,response,(r,s)->{});
        assertThat(response.getStatus()).isEqualTo(413);
        response = new MockHttpServletResponse();
        filter.doFilter(new MockHttpServletRequest("GET","/api/v1/mediax/images"),response,(r,s)->{});
        assertThat(response.getStatus()).isEqualTo(404);
    }
}
