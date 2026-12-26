package com.neora.httpguard;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.web.filter.OncePerRequestFilter;

public final class AuthRateLimitFilter extends OncePerRequestFilter {
    private final HttpGuardPolicy policy;
    private final AttemptLimiter limiter;
    public AuthRateLimitFilter(HttpGuardPolicy policy, AttemptLimiter limiter) { this.policy = policy; this.limiter = limiter; }

    @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        String address = policy.addresses().resolve(request);
        request.setAttribute(ClientAddress.ATTRIBUTE, address);
        String path = RequestPaths.canonical(request.getRequestURI());
        boolean login = path.equals("/api/v1/auth/login");
        boolean register = path.equals("/api/v1/auth/register");
        if (!policy.limitsAuthentication() || !request.getMethod().equals("POST") || (!login && !register)) {
            chain.doFilter(request, response); return;
        }
        AttemptLimiter.Decision decision;
        try {
            String key = policy.namespace() + ":" + policy.service() + ":" + (login ? "login:" : "register:") + address;
            decision = limiter.acquire(key, login ? policy.loginLimit() : policy.registerLimit(),
                    login ? policy.loginWindow() : policy.registerWindow());
        } catch (RuntimeException ex) {
            response.setHeader("Retry-After", "5");
            GuardErrors.send(response, 503, "AUTH_LIMITER_UNAVAILABLE", "Authentication temporarily unavailable; please retry"); return;
        }
        if (!decision.allowed()) {
            response.setHeader("Retry-After", String.valueOf(Math.max(1, decision.retryAfterSeconds())));
            GuardErrors.send(response, 429, "AUTH_RATE_LIMITED", "Too many attempts; please retry later"); return;
        }
        chain.doFilter(request, response);
    }
}
