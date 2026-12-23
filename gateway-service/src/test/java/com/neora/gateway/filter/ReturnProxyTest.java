package com.neora.gateway.filter;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.*;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import static org.assertj.core.api.Assertions.*;
class ReturnProxyTest {
    @Test void ownerAndAdminReturnPathsPreserveBearerIdempotencyAndPrivateHeaders() throws Exception {
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/",e->{
            assertThat(e.getRequestHeaders().getFirst("Authorization")).isEqualTo("Bearer owner-test");
            assertThat(e.getRequestHeaders().getFirst("Idempotency-Key")).isEqualTo("request-test");
            byte[] bytes=e.getRequestURI().toString().getBytes(StandardCharsets.UTF_8);
            e.getResponseHeaders().set("Cache-Control","no-store");e.getResponseHeaders().set("Content-Type","image/jpeg");e.getResponseHeaders().set("X-Content-Type-Options","nosniff");
            e.sendResponseHeaders(200,bytes.length);e.getResponseBody().write(bytes);e.close();
        });server.start();
        try {
            var filter=new AuthHeaderFilter("http://unused","http://unused","http://unused","http://unused","http://unused","http://127.0.0.1:"+server.getAddress().getPort());
            for(String path:new String[]{"/api/v1/returns","/api/v1/returns/eligibility","/api/v1/returns/id/cancel","/api/v1/returns/id/images/photo","/api/v1/admin/returns","/api/v1/admin/returns/id/status","/api/v1/admin/returns/id/images/photo"}) {
                var request=new MockHttpServletRequest("GET",path);request.addHeader("Authorization","Bearer owner-test");request.addHeader("Idempotency-Key","request-test");request.setQueryString("page=1");
                var response=new MockHttpServletResponse();filter.doFilter(request,response,(r,s)->{throw new AssertionError("Unexpected route");});
                assertThat(response.getStatus()).isEqualTo(200);assertThat(response.getContentAsString()).isEqualTo(path+"?page=1");
                assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");assertThat(response.getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
            }
        } finally {server.stop(0);}
    }
}
