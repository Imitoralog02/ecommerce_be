package com.neora.httpguard;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.*;
import static org.assertj.core.api.Assertions.*;

class RequestSizeFilterTest {
    private final HttpGuardPolicy policy = HttpGuardPolicy.from(new MockEnvironment().withProperty("spring.application.name", "gateway-service")
            .withProperty("app.http.max-request-bytes", "128").withProperty("app.http.max-auth-bytes", "64"));
    @Test void rejectsDeclaredOversizeBeforeReadingOrInvokingDownstream() throws Exception {
        var request = new MockHttpServletRequest("POST", "/api/v1/auth/login") {
            @Override public long getContentLengthLong() { return 65; }
            @Override public jakarta.servlet.ServletInputStream getInputStream() { throw new AssertionError("Must not read rejected declared body"); }
        };
        var response = new MockHttpServletResponse();
        new RequestSizeFilter(policy).doFilter(request, response, (r,s)->{throw new AssertionError("Downstream called");});
        assertThat(response.getStatus()).isEqualTo(413);
    }
    @Test void unknownLengthReadsAtMostLimitPlusOneAndDoesNotForward() throws Exception {
        AtomicInteger bytesRead = new AtomicInteger();
        var input = new ByteArrayInputStream(new byte[10000]) {
            @Override public synchronized int read() { int value=super.read();if(value>=0)bytesRead.incrementAndGet();return value; }
            @Override public synchronized int read(byte[] bytes,int offset,int length) {
                int count = super.read(bytes,offset,length); if(count>0) bytesRead.addAndGet(count); return count;
            }
        };
        var request = new MockHttpServletRequest("POST", "/api/v1/products") {
            @Override public long getContentLengthLong() { return -1; }
            @Override public jakarta.servlet.ServletInputStream getInputStream() { return new org.springframework.mock.web.DelegatingServletInputStream(input); }
        };
        var response = new MockHttpServletResponse();
        new RequestSizeFilter(policy).doFilter(request,response,(r,s)->{throw new AssertionError("Downstream called");});
        assertThat(response.getStatus()).isEqualTo(413);
        assertThat(bytesRead.get()).isEqualTo(129);
    }
    @Test void exactLimitPreservesRawBytesAndReader() throws Exception {
        var request = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        byte[] body="a".repeat(64).getBytes(StandardCharsets.UTF_8);request.setContent(body);
        new RequestSizeFilter(policy).doFilter(request,new MockHttpServletResponse(),(r,s)->{
            assertThat(r.getInputStream().readAllBytes()).isEqualTo(body);
            assertThat(r.getReader().readLine()).isEqualTo("a".repeat(64));
        });
    }
    @Test void compressedAndUnexpectedMultipartCannotBypassBound() throws Exception {
        for (boolean compressed : new boolean[]{true,false}) {
            var request = new MockHttpServletRequest("POST", "/api/v1/auth/login");
            if(compressed)request.addHeader("Content-Encoding","gzip");else request.setContentType("multipart/form-data; boundary=x");
            var response = new MockHttpServletResponse();
            new RequestSizeFilter(policy).doFilter(request,response,(r,s)->{throw new AssertionError("Downstream called");});
            assertThat(response.getStatus()).isEqualTo(415);
        }
    }
    @Test void canonicalPathsKeepAuthBodyLimit() throws Exception {
        for (String path : new String[]{"/api/v1/auth/login/","/api/v1/auth/login;ignored=true","/api/v1/auth/%6cogin","/api/v1/other/../auth/login","/api//v1/auth/login"}) {
            assertThat(RequestPaths.canonical(path)).isEqualTo("/api/v1/auth/login");
            var request=new MockHttpServletRequest("POST",path);request.setContent(new byte[65]);
            var response=new MockHttpServletResponse();
            new RequestSizeFilter(policy).doFilter(request,response,(r,s)->{throw new AssertionError("Downstream called");});
            assertThat(response.getStatus()).isEqualTo(413);
        }
    }
}
