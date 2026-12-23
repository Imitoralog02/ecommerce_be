package com.neora.order.admin;
import com.neora.shared.admin.*;
import com.neora.shared.security.AuthenticatedUser;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;
@RestController
public class OrderCreationLookupController {
    private final CreationRequests creates;
    public OrderCreationLookupController(CreationRequests creates){this.creates=creates;}
    @GetMapping({"/api/v1/admin/promotions/requests/{key}","/api/v1/admin/orders/requests/{key}"})
    public Object lookup(@AuthenticationPrincipal AuthenticatedUser actor,@PathVariable UUID key,HttpServletRequest request){AdminOperations.require(actor);return creates.lookup(request.getRequestURI().startsWith("/api/v1/admin/promotions/")?"promotion":"manual-order",actor.id(),key);}
}
