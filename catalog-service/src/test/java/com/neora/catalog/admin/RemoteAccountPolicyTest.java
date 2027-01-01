package com.neora.catalog.admin;
import com.neora.shared.admin.*;
import com.neora.shared.security.AuthenticatedUser;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.mock.web.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import java.net.*;
import java.util.concurrent.atomic.AtomicReference;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
class RemoteAccountPolicyTest {
    @Test void downstreamChecksOriginalSessionAndFailsClosed()throws Exception{var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);var header=new AtomicReference<String>();var query=new AtomicReference<String>();server.createContext("/api/v1/auth/session-check",exchange->{header.set(exchange.getRequestHeaders().getFirst("Authorization"));query.set(exchange.getRequestURI().getQuery());exchange.sendResponseHeaders(403,-1);exchange.close();});server.start();try{ObjectProvider<AccountPolicyChecker> provider=new StaticListableBeanFactory().getBeanProvider(AccountPolicyChecker.class);var filter=new AccountPolicyFilter(provider,"http://127.0.0.1:"+server.getAddress().getPort());SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(new AuthenticatedUser("staff","s@example.test","ADMIN",3),"original-session"));var request=new MockHttpServletRequest("PUT","/api/v1/admin/products/p");var response=new MockHttpServletResponse();var chain=mock(jakarta.servlet.FilterChain.class);filter.doFilter(request,response,chain);assertThat(response.getStatus()).isEqualTo(403);assertThat(header.get()).isEqualTo("Bearer original-session");assertThat(query.get()).contains("path=/api/v1/admin/products/p","method=PUT");verifyNoInteractions(chain);server.stop(0);response=new MockHttpServletResponse();filter.doFilter(new MockHttpServletRequest("GET","/api/v1/admin/products"),response,chain);assertThat(response.getStatus()).isEqualTo(503);verifyNoInteractions(chain);}finally{server.stop(0);SecurityContextHolder.clearContext();}}
}
