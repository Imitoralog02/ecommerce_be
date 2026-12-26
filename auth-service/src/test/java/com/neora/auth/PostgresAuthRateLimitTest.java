package com.neora.auth;

import com.neora.shared.testing.PostgresTestDatabase;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
        "spring.application.name=auth-renamed-for-test","management.health.mail.enabled=false","app.http.rate-limit.enabled=true",
        "app.http.rate-limit.login-limit=2","app.http.rate-limit.register-limit=2",
        "app.jwt.secret=qa-rate-jwt-72M8rT1vZ0xC4nQ9kD5sW3fG",
        "app.auth.reset-secret=qa-rate-reset-4N8yP2wA6jL0cR9xD3mG5sV7"})
@EnabledIfEnvironmentVariable(named="AUTH_TEST_DB_URL",matches=".+")
@EnabledIfEnvironmentVariable(named="GUARD_REDIS_TEST_PORT",matches="[0-9]+")
class PostgresAuthRateLimitTest {
    static PostgresTestDatabase database;
    static final String NAMESPACE="qa-auth-rate-"+UUID.randomUUID();
    @Autowired Environment environment;
    @Autowired JdbcTemplate jdbc;
    final HttpClient client=HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
    @DynamicPropertySource static void configure(DynamicPropertyRegistry properties) {
        database=new PostgresTestDatabase("authrate",System.getenv("AUTH_TEST_DB_URL"),System.getenv("AUTH_TEST_DB_USERNAME"),System.getenv("AUTH_TEST_DB_PASSWORD"));
        properties.add("spring.datasource.url",database::url);
        properties.add("spring.datasource.username",()->System.getenv("AUTH_TEST_DB_USERNAME"));
        properties.add("spring.datasource.password",()->System.getenv("AUTH_TEST_DB_PASSWORD"));
        properties.add("spring.data.redis.host",()->"127.0.0.1");
        properties.add("spring.data.redis.port",()->System.getenv("GUARD_REDIS_TEST_PORT"));
        properties.add("app.http.rate-limit.namespace",()->NAMESPACE);
    }
    @AfterAll static void cleanup(){if(database!=null)database.close();}
    URI uri(String path){return URI.create("http://127.0.0.1:"+environment.getProperty("local.server.port")+path);}
    HttpResponse<Void> post(String path,String body,boolean chunked,String fakeAddress) throws Exception {
        byte[] bytes=body.getBytes(StandardCharsets.UTF_8);
        var publisher=chunked?HttpRequest.BodyPublishers.ofInputStream(()->new ByteArrayInputStream(bytes)):HttpRequest.BodyPublishers.ofByteArray(bytes);
        return client.send(HttpRequest.newBuilder(uri(path)).header("Content-Type","application/json")
                .header("X-Forwarded-For",fakeAddress).POST(publisher).build(),HttpResponse.BodyHandlers.discarding());
    }
    @Test void directAuthRegistrationAndLoginCannotBypassQuotasUsingSpoofedIp() throws Exception {
        for(int i=0;i<3;i++) {
            String body="{\"email\":\"qa-rate-"+i+"@example.test\",\"password\":\"Testing123!\",\"fullName\":\"QA Rate\"}";
            var result=post("/api/v1/auth/register",body,false,"198.51.100."+(i+1));
            assertThat(result.statusCode()).isEqualTo(i<2?201:429);
            if(i==2)assertThat(result.headers().firstValue("Retry-After")).isPresent();
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account.users WHERE email LIKE 'qa-rate-%@example.test'",Long.class)).isEqualTo(2);
        for(int i=0;i<3;i++) {
            var result=post("/api/v1/auth/login","{\"email\":\"absent@example.test\",\"password\":\"Testing123!\"}",false,"192.0.2."+(i+1));
            assertThat(result.statusCode()).isEqualTo(i<2?401:429);
        }
    }
    @Test void authBodyAndCorsAreCheckedBeforeControllerAndAuthentication() throws Exception {
        assertThat(post("/api/v1/auth/login","a".repeat(32769),true,"198.51.100.10").statusCode()).isEqualTo(413);
        var allowed=client.send(HttpRequest.newBuilder(uri("/api/v1/auth/register"))
                .header("Origin","http://localhost:5173").header("Access-Control-Request-Method","POST")
                .method("OPTIONS",HttpRequest.BodyPublishers.noBody()).build(),HttpResponse.BodyHandlers.discarding());
        assertThat(allowed.statusCode()).isEqualTo(200);
        var denied=client.send(HttpRequest.newBuilder(uri("/api/v1/auth/register"))
                .header("Origin","https://evil.invalid").header("Content-Type","application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{}")).build(),HttpResponse.BodyHandlers.discarding());
        assertThat(denied.statusCode()).isEqualTo(403);
    }
}
