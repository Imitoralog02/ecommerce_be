package com.neora.catalog.inventory;

import com.neora.shared.security.AuthenticatedUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/admin/products/{productId}")
public class AdminInventoryController {
    @org.springframework.beans.factory.annotation.Autowired(required=false) private com.neora.shared.admin.CreationRequests creates;
    private final InventoryRepository inventory;
    private final InventoryManagementService management;
    public AdminInventoryController(InventoryRepository inventory,InventoryManagementService management) { this.inventory=inventory; this.management=management; }
    @GetMapping("/variants") public List<Map<String,Object>> variants(@PathVariable String productId) { return inventory.variants(productId); }
    @GetMapping("/stock-movements") public List<InventoryRepository.Movement> history(@PathVariable String productId,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="100") int size) {
        return inventory.history(productId,Math.max(0,page),Math.min(200,Math.max(1,size)));
    }
    @PostMapping("/variants") public Map<String,String> create(@PathVariable String productId,@Valid @RequestBody VariantRequest request) {
        return Map.of("id",management.create(productId,request.size(),request.color()));
    }
    @PatchMapping("/variants/active") public void active(@PathVariable String productId,@Valid @RequestBody ActiveRequest request) {
        inventory.setActive(management.variant(productId,request.size(),request.color()),request.active());
    }
    @PostMapping("/stock-adjustments") public Map<String,Integer> adjust(@PathVariable String productId,
            @AuthenticationPrincipal AuthenticatedUser user,@RequestHeader("Idempotency-Key") String key,@Valid @RequestBody Adjustment request) {
        if(!key.matches("[A-Za-z0-9_-]{8,128}")) throw new IllegalArgumentException("Idempotency-Key không hợp lệ");
        if(key.matches("[0-9a-fA-F-]{36}")) {
            if(creates==null)throw new IllegalStateException("CreationRequests is required for keyed creates");
            return creates.execute("stock-adjustment",user.id(),java.util.UUID.fromString(key),Map.of("productId",productId,"input",request),Map.class,
                    ()->Map.of("available",inventory.adjust(management.variant(productId,request.size(),request.color()),request.delta(),"ADMIN:"+key,user.id(),request.reason().trim(),request.warehouseId())));
        }
        int available=inventory.adjust(management.variant(productId,request.size(),request.color()),request.delta(),"ADMIN:"+key,user.id(),request.reason().trim(),request.warehouseId());
        return Map.of("available",available);
    }
    public record VariantRequest(@NotBlank String size,@NotBlank String color) {}
    public record ActiveRequest(@NotBlank String size,@NotBlank String color,boolean active) {}
    public record Adjustment(@NotBlank String size,@NotBlank String color,int delta,@NotBlank @Size(max=300) String reason,String warehouseId) {
        public Adjustment(String size,String color,int delta,String reason){this(size,color,delta,reason,null);}
    }
}
