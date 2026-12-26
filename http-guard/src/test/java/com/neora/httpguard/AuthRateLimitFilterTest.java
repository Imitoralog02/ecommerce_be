package com.neora.httpguard;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.*;
import static org.assertj.core.api.Assertions.*;

class AuthRateLimitFilterTest {
    private HttpGuardPolicy policy(String service) { return HttpGuardPolicy.from(new MockEnvironment().withProperty("spring.application.name", service)); }
    @Test void blocksBothGatewayAndDirectAuthWithRetryAfter() throws Exception {
        for(String service:new String[]{"gateway-service","auth-service"}) {
            var filter=new AuthRateLimitFilter(policy(service),(key,limit,window)->new AttemptLimiter.Decision(false,42));
            var response=new MockHttpServletResponse();
            filter.doFilter(new MockHttpServletRequest("POST","/api/v1/auth/login"),response,(r,s)->{throw new AssertionError("Downstream called");});
            assertThat(response.getStatus()).isEqualTo(429);
            assertThat(response.getHeader("Retry-After")).isEqualTo("42");
            assertThat(response.getContentAsString()).contains("AUTH_RATE_LIMITED");
        }
    }
    @Test void redisFailureClosesOnlyLoginAndRegistrationNotGuestOrLogout() throws Exception {
        var filter=new AuthRateLimitFilter(policy("auth-service"),(key,limit,window)->{throw new IllegalStateException("private store exception");});
        for(String path:new String[]{"login","register"}) {
            var response=new MockHttpServletResponse();
            filter.doFilter(new MockHttpServletRequest("POST","/api/v1/auth/"+path),response,(r,s)->{throw new AssertionError("Downstream called");});
            assertThat(response.getStatus()).isEqualTo(503);
            assertThat(response.getContentAsString()).doesNotContain("private store exception");
        }
        AtomicInteger calls=new AtomicInteger();
        for(String path:new String[]{"/api/v1/products","/api/v1/auth/logout","/api/v1/auth/refresh"}) {
            var response=new MockHttpServletResponse();
            filter.doFilter(new MockHttpServletRequest("POST",path),response,(r,s)->calls.incrementAndGet());
        }
        assertThat(calls.get()).isEqualTo(3);
    }
    @Test void separateEndpointPoliciesAndServiceNamespacesDoNotCountTwice() throws Exception {
        AtomicReference<String> captured=new AtomicReference<>();
        for(String service:new String[]{"gateway-service","auth-service"})for(String path:new String[]{"login","register"}) {
            var filter=new AuthRateLimitFilter(policy(service),(key,limit,window)->{
                captured.set(key);assertThat(limit).isEqualTo(path.equals("login")?10:5);
                assertThat(window).isEqualTo(path.equals("login")?60:600);
                return new AttemptLimiter.Decision(true,1);
            });
            var request=new MockHttpServletRequest("POST","/api/v1/auth/"+path);
            request.setRemoteAddr("198.51.100.2");request.addHeader("X-Forwarded-For","192.0.2.2");
            filter.doFilter(request,new MockHttpServletResponse(),(r,s)->{});
            assertThat(captured.get()).contains(":"+service+":"+path+":198.51.100.2");
        }
    }
    @Test void equivalentPathsStillConsumeQuotaAndPreflightDoesNot() throws Exception {
        AtomicInteger calls=new AtomicInteger();
        var filter=new AuthRateLimitFilter(policy("gateway-service"),(key,limit,window)->{calls.incrementAndGet();return new AttemptLimiter.Decision(true,1);});
        for(String path:new String[]{"login/","login;x=1","%6cogin","../auth/login"}) {
            filter.doFilter(new MockHttpServletRequest("POST","/api/v1/auth/"+path),new MockHttpServletResponse(),(r,s)->{});
        }
        filter.doFilter(new MockHttpServletRequest("OPTIONS","/api/v1/auth/login"),new MockHttpServletResponse(),(r,s)->{});
        assertThat(calls.get()).isEqualTo(4);
    }
}
