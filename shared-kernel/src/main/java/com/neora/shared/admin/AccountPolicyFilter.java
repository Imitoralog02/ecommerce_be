package com.neora.shared.admin;

import com.neora.shared.security.AuthenticatedUser;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.server.ResponseStatusException;
import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;

@Component
@Order(100)
@ConditionalOnProperty(name="app.account-policy.enabled",havingValue="true",matchIfMissing=true)
public class AccountPolicyFilter extends OncePerRequestFilter {
    private final AccountPolicyChecker local;
    private final String authUrl;
    private final HttpClient client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    public AccountPolicyFilter(ObjectProvider<AccountPolicyChecker> local,@Value("${AUTH_URL:http://localhost:8081}") String authUrl) {this.local=local.getIfAvailable();this.authUrl=authUrl;}
    @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain) throws ServletException,IOException {
        response.setHeader("Cache-Control","no-store");
        var authentication=SecurityContextHolder.getContext().getAuthentication();
        if(authentication!=null && authentication.getPrincipal() instanceof AuthenticatedUser user) {
            try {
                if(local!=null) local.check(user,request.getRequestURI(),request.getMethod());
                else {
                    String query="?path="+java.net.URLEncoder.encode(request.getRequestURI(),java.nio.charset.StandardCharsets.UTF_8)+"&method="+request.getMethod();
                    var check=HttpRequest.newBuilder(URI.create(authUrl+"/api/v1/auth/session-check"+query)).timeout(Duration.ofSeconds(5)).header("Authorization","Bearer "+authentication.getCredentials()).GET().build();
                    int status=client.send(check,HttpResponse.BodyHandlers.discarding()).statusCode();
                    if(status!=200) {response.setStatus(status==401?401:status==403?403:503);return;}
                }
            } catch(ResponseStatusException denied) {response.setStatus(denied.getStatusCode().value());return;}
            catch(InterruptedException interrupted) {Thread.currentThread().interrupt();response.setStatus(503);return;}
            catch(IOException|IllegalArgumentException|org.springframework.dao.DataAccessException unavailable) {response.setStatus(503);return;}
        }
        chain.doFilter(request,response);
    }
}
