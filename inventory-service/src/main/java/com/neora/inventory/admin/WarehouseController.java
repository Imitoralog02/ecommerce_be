package com.neora.inventory.admin;

import com.neora.inventory.inventory.InventoryRepository;
import com.neora.shared.admin.*;
import com.neora.shared.security.AuthenticatedUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin/warehouses")
public class WarehouseController {
    private final WarehouseRepository warehouses;
    private final InventoryRepository inventory;
    private final CreationRequests creates;
    public WarehouseController(WarehouseRepository warehouses,InventoryRepository inventory,CreationRequests creates) {
        this.warehouses=warehouses;this.inventory=inventory;this.creates=creates;
    }
    public record Edit(@NotBlank @Size(max=100) String name,@NotNull @Size(max=300) String address,
                       @Min(0) @Max(10000) int position,boolean active) {}
    public record Transfer(@NotBlank String variantId,@NotBlank String sourceId,@NotBlank String destinationId,
                           @Min(1) @Max(1000000) int quantity,@NotBlank @Size(max=300) String reason) {}
    public record Adjustment(@NotBlank String variantId,int delta,@NotBlank @Size(max=300) String reason) {}
    @GetMapping public Object list(@AuthenticationPrincipal AuthenticatedUser user){AdminOperations.require(user);return warehouses.list();}
    @PostMapping public Object create(@AuthenticationPrincipal AuthenticatedUser user,@RequestHeader("Idempotency-Key") UUID key,@Valid @RequestBody Edit input){AdminOperations.require(user);return creates.execute("warehouse",user.id(),key,input,java.util.Map.class,()->warehouses.save(null,input,user.id()));}
    @PutMapping("/{id}") public Object edit(@AuthenticationPrincipal AuthenticatedUser user,@PathVariable String id,@Valid @RequestBody Edit input){AdminOperations.require(user);return warehouses.save(id,input,user.id());}
    @GetMapping("/{id}/stock") public Object stock(@AuthenticationPrincipal AuthenticatedUser user,@PathVariable String id,@RequestParam(required=false) String productId,@RequestParam(defaultValue="0") int page){AdminOperations.require(user);return warehouses.stock(id,productId,page);}
    @GetMapping("/{id}/stock/search")
    public WarehouseRepository.StockPage searchStock(@AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable String id, @RequestParam(required=false) String productId,
            @RequestParam(defaultValue="0") int page, @RequestParam(defaultValue="50") int size,
            @RequestParam(required=false) String keyword,
            @RequestParam(defaultValue="ALL") WarehouseRepository.StockFilter stockFilter) {
        AdminOperations.require(user);
        return warehouses.searchStock(id, productId, page, size, keyword, stockFilter);
    }
    @GetMapping("/movements") public Object history(@AuthenticationPrincipal AuthenticatedUser user,@RequestParam(required=false) String warehouseId,@RequestParam(defaultValue="0") int page){AdminOperations.require(user);return warehouses.history(warehouseId,page);}
    @PostMapping("/transfers") public Object transfer(@AuthenticationPrincipal AuthenticatedUser user,@RequestHeader("Idempotency-Key") UUID key,@Valid @RequestBody Transfer input){AdminOperations.require(user);return creates.execute("warehouse-transfer",user.id(),key,input,java.util.Map.class,()->warehouses.transfer(input,user.id(),key));}
    @PostMapping("/{id}/adjustments") public Object adjust(@AuthenticationPrincipal AuthenticatedUser user,@PathVariable String id,@RequestHeader("Idempotency-Key") UUID key,@Valid @RequestBody Adjustment input){AdminOperations.require(user);return creates.execute("stock-adjustment",user.id(),key,java.util.Map.of("warehouseId",id,"input",input),java.util.Map.class,()->java.util.Map.of("available",inventory.adjust(input.variantId(),input.delta(),"ADMIN:"+key,user.id(),input.reason().trim(),id)));}
}
