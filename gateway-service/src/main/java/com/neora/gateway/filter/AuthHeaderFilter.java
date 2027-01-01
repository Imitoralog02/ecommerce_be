package com.neora.gateway.filter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import com.neora.httpguard.ClientAddress;
import com.neora.httpguard.HttpGuardPolicy;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

@Component
public class AuthHeaderFilter extends OncePerRequestFilter {
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    private final String auth;
    private final String catalog;
    private final String cart;
    private final String order;
    private final String notification;
    private final String customer;
    private final String payment;
    private final HttpGuardPolicy policy;

    @Autowired
    public AuthHeaderFilter(@Value("${services.auth}") String auth,
                            @Value("${services.catalog}") String catalog,
                            @Value("${services.cart}") String cart,
                            @Value("${services.order}") String order,
                            @Value("${services.notification}") String notification,
                            @Value("${services.customer}") String customer,
                            @Value("${services.payment:http://localhost:8088}") String payment,
                            HttpGuardPolicy policy) {
        this.auth = auth; this.catalog = catalog; this.cart = cart; this.order = order;
        this.notification = notification; this.customer = customer;
        this.payment = payment;
        this.policy = policy;
    }

    // Explicit defaults for isolated proxy tests; production always injects validated policy.
    AuthHeaderFilter(String auth, String catalog, String cart, String order, String notification, String customer) {
        this(auth, catalog, cart, order, notification, customer, "http://localhost:8088",
                HttpGuardPolicy.from(new org.springframework.core.env.StandardEnvironment()));
    }

    AuthHeaderFilter(String auth,String catalog,String cart,String order,String notification,String customer,HttpGuardPolicy policy){
        this(auth,catalog,cart,order,notification,customer,"http://localhost:8088",policy);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (!request.getRequestURI().startsWith("/api/v1/")) {
            chain.doFilter(request, response);
            return;
        }
        try {
            String query = request.getQueryString();
            URI uri = URI.create(route(request.getRequestURI()) + request.getRequestURI()
                    + (query == null ? "" : "?" + query));
            int maximum = policy.bodyLimit(request.getRequestURI());
            if (request.getContentLengthLong() > maximum) { response.sendError(413, "Request too large"); return; }
            byte[] body = request.getInputStream().readNBytes(maximum + 1);
            if (body.length > maximum) { response.sendError(413, "Request too large"); return; }
            HttpRequest.Builder outbound = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(matches(request.getRequestURI(), "/api/v1/chatbot") ? 40 : 15))
                    .method(request.getMethod(), body.length == 0 ? HttpRequest.BodyPublishers.noBody()
                            : HttpRequest.BodyPublishers.ofByteArray(body));
            copy(request, outbound, HttpHeaders.AUTHORIZATION);
            copy(request, outbound, HttpHeaders.CONTENT_TYPE);
            copy(request, outbound, "Idempotency-Key");
            if(request.getRequestURI().equals("/api/v1/payments/sepay/ipn"))copy(request,outbound,"X-Secret-Key");
            // Never relay user-controlled forwarding headers. Auth trusts this only
            // when the gateway socket peer is explicitly listed as a trusted proxy.
            Object verified = request.getAttribute(ClientAddress.ATTRIBUTE);
            if (verified instanceof String address) outbound.header("X-Forwarded-For", address);
            HttpResponse<byte[]> upstream = client.send(outbound.build(), HttpResponse.BodyHandlers.ofByteArray());
            response.setStatus(upstream.statusCode());
            upstream.headers().firstValue("content-type").ifPresent(response::setContentType);
            upstream.headers().firstValue("cache-control").ifPresent(value -> response.setHeader(HttpHeaders.CACHE_CONTROL, value));
            upstream.headers().firstValue("x-content-type-options").ifPresent(value -> response.setHeader("X-Content-Type-Options", value));
            upstream.headers().firstValue("content-disposition").ifPresent(value -> response.setHeader(HttpHeaders.CONTENT_DISPOSITION, value));
            upstream.headers().firstValue("retry-after").ifPresent(value -> response.setHeader("Retry-After", value));
            upstream.headers().firstValue("content-security-policy").ifPresent(value -> response.setHeader("Content-Security-Policy",value));
            upstream.headers().firstValue("referrer-policy").ifPresent(value -> response.setHeader("Referrer-Policy",value));
            response.getOutputStream().write(upstream.body());
        } catch (IOException ex) {
            response.sendError(HttpStatus.SERVICE_UNAVAILABLE.value(), "Upstream service unavailable");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            response.sendError(HttpStatus.SERVICE_UNAVAILABLE.value(), "Upstream request interrupted");
        } catch (IllegalArgumentException ex) {
            response.sendError(HttpStatus.NOT_FOUND.value());
        }
    }

    private String route(String path) {
        if(matches(path,"/api/v1/payments")||matches(path,"/api/v1/admin/payments"))return payment;
        if (matches(path, "/api/v1/chatbot")) return customer;
        if (matches(path,"/api/v1/returns") || matches(path,"/api/v1/admin/returns")) return customer;
        if (path.matches("/api/v1/products/[^/]+/reviews") || matches(path,"/api/v1/reviews")) return customer;
        if (matches(path,"/api/v1/admin/warehouses")) return catalog;
        if (matches(path,"/api/v1/admin/products") || matches(path,"/api/v1/admin/flash-sales")) return catalog;
        if (matches(path,"/api/v1/admin/categories") || matches(path,"/api/v1/admin/catalog-images") || matches(path,"/api/v1/catalog-images") || matches(path,"/api/v1/admin/banners") || matches(path,"/api/v1/storefront") || matches(path,"/api/v1/admin/storefront-config") || matches(path,"/api/v1/admin/audit/catalog")) return catalog;
        if (matches(path,"/api/v1/admin/customers") || matches(path,"/api/v1/admin/staff") || matches(path,"/api/v1/admin/access") || matches(path,"/api/v1/admin/audit/accounts")) return auth;
        if (matches(path,"/api/v1/admin/reviews") || matches(path,"/api/v1/admin/tickets") || matches(path,"/api/v1/support") || matches(path,"/api/v1/admin/audit/customer")) return customer;
        if (matches(path,"/api/v1/admin/campaigns")) return notification;
        if (matches(path,"/api/v1/admin/reports/refunds")) return customer;
        if (matches(path,"/api/v1/admin/reports") || matches(path,"/api/v1/admin/order-notes")) return order;
        if (matches(path,"/api/v1/admin/promotions")) return order;
        if (matches(path, "/api/v1/auth") || path.equals("/api/v1/me")) return auth;
        if (matches(path, "/api/v1/products") || matches(path, "/api/v1/categories")
                || matches(path, "/api/v1/flash-sales")) return catalog;
        if (matches(path, "/api/v1/cart")) return cart;
        if (matches(path, "/api/v1/admin/orders") || matches(path, "/api/v1/orders") || matches(path, "/api/v1/promotions")) return order;
        if (matches(path, "/api/v1/notifications")) return notification;
        if (matches(path, "/api/v1/addresses") || matches(path, "/api/v1/wishlist") || matches(path, "/api/v1/media")) return customer;
        throw new IllegalArgumentException("Unknown route");
    }

    private boolean matches(String path, String prefix) {
        return path.equals(prefix) || path.startsWith(prefix + "/");
    }

    private void copy(HttpServletRequest source, HttpRequest.Builder target, String name) {
        String value = source.getHeader(name);
        if (value != null) target.header(name, value);
    }
}
