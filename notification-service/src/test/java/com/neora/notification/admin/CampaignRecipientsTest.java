package com.neora.notification.admin;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import static org.assertj.core.api.Assertions.*;
class CampaignRecipientsTest {
    @Test void resolvesEnabledDirectoryAndSelectedRecipientsOverAuthorizedHttp()throws Exception{
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);var bearer=new AtomicReference<String>();var selected=new AtomicReference<String>();
        server.createContext("/api/v1/admin/customers",exchange->{bearer.set(exchange.getRequestHeaders().getFirst("Authorization"));String json;if(exchange.getRequestMethod().equals("POST")){selected.set(new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.UTF_8));json="[\"a\"]";}else json="{\"content\":[{\"id\":\"a\",\"enabled\":true},{\"id\":\"b\",\"enabled\":false}],\"page\":0,\"size\":100,\"totalElements\":2,\"totalPages\":1}";byte[] bytes=json.getBytes(StandardCharsets.UTF_8);exchange.getResponseHeaders().set("Content-Type","application/json");exchange.sendResponseHeaders(200,bytes.length);exchange.getResponseBody().write(bytes);exchange.close();});server.start();
        try{var resolver=new CampaignRecipients("http://127.0.0.1:"+server.getAddress().getPort());assertThat(resolver.resolve("Bearer admin-session",List.of(),true)).containsExactly("a");assertThat(bearer.get()).isEqualTo("Bearer admin-session");assertThat(resolver.resolve("Bearer admin-session",List.of("a"),false)).containsExactly("a");assertThat(selected.get()).contains("customerIds","a");}finally{server.stop(0);}
    }
}
