package com.neora.inventory.reference;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.IOException;

@Component
@Order(100)
@ConditionalOnProperty(name="app.catalog-reference.enabled",havingValue="true",matchIfMissing=true)
public class CatalogReferenceFilter extends OncePerRequestFilter {
    private final CatalogReferences references;
    public CatalogReferenceFilter(CatalogReferences references){this.references=references;}
    @Override protected boolean shouldNotFilter(HttpServletRequest request) {
        String path=request.getRequestURI();
        return path.startsWith("/actuator/") || path.endsWith("/release") || path.endsWith("/finalize") || path.endsWith("/confirm");
    }
    @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain)throws ServletException,IOException {
        try{references.refresh();}catch(RuntimeException unavailable){response.sendError(503,"Catalog reference unavailable; stock unchanged");return;}
        chain.doFilter(request,response);
    }
}
