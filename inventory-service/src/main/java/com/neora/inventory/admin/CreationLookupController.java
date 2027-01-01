package com.neora.inventory.admin;

import com.neora.shared.admin.*;
import com.neora.shared.security.AuthenticatedUser;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
public class CreationLookupController {
    private final CreationRequests requests;
    public CreationLookupController(CreationRequests requests){this.requests=requests;}
    @GetMapping({"/api/v1/admin/warehouses/requests/{key}","/api/v1/admin/warehouses/transfers/requests/{key}","/api/v1/admin/warehouses/adjustments/requests/{key}"})
    public Object lookup(@AuthenticationPrincipal AuthenticatedUser actor,@PathVariable UUID key,HttpServletRequest request){
        AdminOperations.require(actor);String path=request.getRequestURI();
        String scope=path.contains("/transfers/")?"warehouse-transfer":path.contains("/adjustments/")?"stock-adjustment":"warehouse";
        return requests.lookup(scope,actor.id(),key);
    }
}
