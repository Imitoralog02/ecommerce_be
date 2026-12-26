package com.neora.gateway.filter;

import com.neora.gateway.GatewayApplication;
import com.neora.httpguard.AttemptLimiter;
import com.neora.httpguard.RedisAttemptLimiter;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayInputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(classes={GatewayApplication.class,GatewayGuardHttpTest.Faults.class},webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties={"spring.application.name=gateway-renamed-for-test","app.http.max-request-bytes=128","app.http.max-auth-bytes=64","app.http.rate-limit.login-limit=2",
                "app.http.rate-limit.register-limit=2","app.http.trusted-proxies=127.0.0.1,::1"})
@EnabledIfEnvironmentVariable(named="GUARD_REDIS_TEST_PORT",matches="[0-9]+")
class GatewayGuardHttpTest {
    static HttpServer upstream;
    static final AtomicInteger forwarded=new AtomicInteger();
    static final AtomicReference<String> forwardedAddress=new AtomicReference<>();
    static final AtomicReference<byte[]> forwardedBody=new AtomicReference<>();
    static final AtomicBoolean outage=new AtomicBoolean();
    static final HttpClient client=HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
    @Autowired Environment environment;

    @DynamicPropertySource static void configure(DynamicPropertyRegistry properties) throws Exception {
        upstream=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        upstream.createContext("/",exchange->{
            forwarded.incrementAndGet();forwardedAddress.set(exchange.getRequestHeaders().getFirst("X-Forwarded-For"));
            forwardedBody.set(exchange.getRequestBody().readAllBytes());
            String path=exchange.getRequestURI().getPath();
            int status=path.endsWith("login")?401:path.endsWith("register")?201:200;
            byte[] body="{}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type","application/json");
            if(path.endsWith("refresh")){status=429;exchange.getResponseHeaders().set("Retry-After","17");}
            exchange.sendResponseHeaders(status,body.length);exchange.getResponseBody().write(body);exchange.close();
        });upstream.start();
        String url="http://127.0.0.1:"+upstream.getAddress().getPort();
        for(String name:new String[]{"auth","catalog","cart","order","notification","customer"})properties.add("services."+name,()->url);
        properties.add("spring.data.redis.port",()->System.getenv("GUARD_REDIS_TEST_PORT"));
        properties.add("spring.data.redis.host",()->"127.0.0.1");
        properties.add("app.http.rate-limit.namespace",()->"qa-http-"+UUID.randomUUID());
    }
    @AfterAll static void stop(){if(upstream!=null)upstream.stop(0);}
    URI uri(String path){return URI.create("http://127.0.0.1:"+environment.getProperty("local.server.port")+path);}
    HttpResponse<String> send(String path,String address,byte[] body,boolean chunked,String origin) throws Exception {
        var publisher=chunked?HttpRequest.BodyPublishers.ofInputStream(()->new ByteArrayInputStream(body)):HttpRequest.BodyPublishers.ofByteArray(body);
        var request=HttpRequest.newBuilder(uri(path)).header("Content-Type","application/json").header("X-Forwarded-For",address).POST(publisher);
        if(origin!=null)request.header("Origin",origin);
        return client.send(request.build(),HttpResponse.BodyHandlers.ofString());
    }
    @Test void actualCorsPreflightAllowsOnlyExactOriginAndNeverProxiesDeniedRequests() throws Exception {
        int before=forwarded.get();
        for(String origin:new String[]{"http://localhost:5173","https://evil.invalid"}) {
            var result=client.send(HttpRequest.newBuilder(uri("/api/v1/auth/login")).header("Origin",origin)
                    .header("Access-Control-Request-Method","POST").header("Access-Control-Request-Headers","Content-Type,Authorization")
                    .method("OPTIONS",HttpRequest.BodyPublishers.noBody()).build(),HttpResponse.BodyHandlers.ofString());
            assertThat(result.statusCode()).isEqualTo(origin.contains("localhost")?200:403);
            if(origin.contains("localhost"))assertThat(result.headers().firstValue("Access-Control-Allow-Origin")).contains(origin);
            else assertThat(result.headers().firstValue("Access-Control-Allow-Origin")).isEmpty();
        }
        assertThat(send("/api/v1/auth/register","198.51.100.10",new byte[0],false,"https://evil.invalid").statusCode()).isEqualTo(403);
        assertThat(forwarded.get()).isEqualTo(before);
    }
    @Test void actualLoginAndRegistrationRateLimitAttemptsBeforeUpstream() throws Exception {
        for(String endpoint:new String[]{"login","register"}) {
            int before=forwarded.get();
            for(int i=0;i<2;i++)assertThat(send("/api/v1/auth/"+endpoint,"198.51.100.20",new byte[0],false,null).statusCode()).isEqualTo(endpoint.equals("login")?401:201);
            var blocked=send("/api/v1/auth/"+endpoint,"198.51.100.20",new byte[0],false,"http://localhost:5173");
            assertThat(blocked.statusCode()).isEqualTo(429);
            assertThat(blocked.headers().firstValue("Retry-After")).isPresent();
            assertThat(blocked.headers().firstValue("Access-Control-Expose-Headers").orElse("")).contains("Retry-After");
            assertThat(forwarded.get()).isEqualTo(before+2);
        }
        assertThat(forwardedAddress.get()).isEqualTo("198.51.100.20");
    }
    @Test void actualFixedAndChunkedBodiesBoundedWithExactLimitPreserved() throws Exception {
        for(boolean chunked:new boolean[]{false,true}) {
            int before=forwarded.get();
            assertThat(send("/api/v1/auth/login","198.51.100.30",new byte[65],chunked,null).statusCode()).isEqualTo(413);
            assertThat(send("/api/v1/products","198.51.100.30",new byte[129],chunked,null).statusCode()).isEqualTo(413);
            assertThat(send("/api/v1/media/images","198.51.100.30",new byte[10*1024*1024+1],chunked,null).statusCode()).isEqualTo(413);
            assertThat(forwarded.get()).isEqualTo(before);
        }
        byte[] exact="a".repeat(64).getBytes(StandardCharsets.UTF_8);
        assertThat(send("/api/v1/auth/login","198.51.100.31",exact,true,null).statusCode()).isEqualTo(401);
        assertThat(forwardedBody.get()).isEqualTo(exact);
    }
    @Test void storeOutageReturns503ButGuestCatalogRemainsUsableAndRetryAfterPassesThrough() throws Exception {
        outage.set(true);
        try {
            assertThat(send("/api/v1/auth/login","198.51.100.40",new byte[0],false,null).statusCode()).isEqualTo(503);
            assertThat(send("/api/v1/products","198.51.100.40",new byte[0],false,null).statusCode()).isEqualTo(200);
        } finally {outage.set(false);}
        var result=send("/api/v1/auth/refresh","198.51.100.40",new byte[0],false,null);
        assertThat(result.statusCode()).isEqualTo(429);
        assertThat(result.headers().firstValue("Retry-After")).contains("17");
    }
    @Test void actualGuestGetAndValidMultipartPreserveRoutesAndBodies() throws Exception {
        var guest=client.send(HttpRequest.newBuilder(uri("/api/v1/products")).GET().build(),HttpResponse.BodyHandlers.ofString());
        assertThat(guest.statusCode()).isEqualTo(200);
        byte[] body="--sample\r\nContent-Disposition: form-data; name=purpose\r\n\r\nREVIEW\r\n--sample--\r\n".getBytes(StandardCharsets.UTF_8);
        var upload=client.send(HttpRequest.newBuilder(uri("/api/v1/media/images"))
                .header("Content-Type","multipart/form-data; boundary=sample")
                .POST(HttpRequest.BodyPublishers.ofInputStream(()->new ByteArrayInputStream(body))).build(),HttpResponse.BodyHandlers.ofString());
        assertThat(upload.statusCode()).isEqualTo(200);
        assertThat(forwardedBody.get()).isEqualTo(body);
    }
    @TestConfiguration static class Faults {
        @Bean AttemptLimiter testAttemptLimiter(StringRedisTemplate redis){
            var delegate=new RedisAttemptLimiter(redis);
            return (key,limit,window)->{if(outage.get())throw new IllegalStateException("Test store outage");return delegate.acquire(key,limit,window);};
        }
    }
}
