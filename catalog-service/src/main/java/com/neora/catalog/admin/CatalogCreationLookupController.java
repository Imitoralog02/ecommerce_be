package com.neora.catalog.admin;

import com.neora.shared.admin.*;
import com.neora.shared.security.AuthenticatedUser;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
public class CatalogCreationLookupController {
    private final CreationRequests creates;
    @org.springframework.beans.factory.annotation.Autowired private com.neora.catalog.integration.InventoryClient remoteInventory;
    public CatalogCreationLookupController(CreationRequests creates){this.creates=creates;}
    private static final Map<String,String> SCOPES=Map.of(
            "/api/v1/admin/products/requests","product",
            "/api/v1/admin/categories/requests","category",
            "/api/v1/admin/banners/requests","banner",
            "/api/v1/admin/flash-sales/requests","flash-sale",
            "/api/v1/admin/warehouses/requests","warehouse",
            "/api/v1/admin/warehouses/transfers/requests","warehouse-transfer",
            "/api/v1/admin/warehouses/adjustments/requests","stock-adjustment");
    @GetMapping({"/api/v1/admin/products/requests/{key}","/api/v1/admin/categories/requests/{key}",
            "/api/v1/admin/banners/requests/{key}","/api/v1/admin/flash-sales/requests/{key}",
            "/api/v1/admin/warehouses/requests/{key}","/api/v1/admin/warehouses/transfers/requests/{key}",
            "/api/v1/admin/warehouses/adjustments/requests/{key}"})
    public Object lookup(@AuthenticationPrincipal AuthenticatedUser actor,@PathVariable UUID key,HttpServletRequest request) {
        AdminOperations.require(actor);
        String path=request.getRequestURI();
        if(path.startsWith("/api/v1/admin/warehouses/"))return remoteInventory.forwardCurrentBody();
        return creates.lookup(SCOPES.get(path.substring(0,path.lastIndexOf('/'))),actor.id(),key);
    }
}
