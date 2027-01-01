package com.neora.inventory.inventory;

import com.neora.inventory.flashsale.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;

@RestController
@RequestMapping("/internal/inventory")
public class InventoryInternalController {
    private final JdbcTemplate jdbc;
    private final FlashSaleAllocationRepository allocations;
    private final InventoryRepository stock;
    private final InventoryManagementService management;
    private final byte[] key;
    public InventoryInternalController(JdbcTemplate jdbc,FlashSaleAllocationRepository allocations,InventoryRepository stock,InventoryManagementService management,@Value("${app.internal-api-key}") String key){this.jdbc=jdbc;this.allocations=allocations;this.stock=stock;this.management=management;this.key=key.getBytes(StandardCharsets.UTF_8);}
    private void auth(String supplied){if(supplied==null||!MessageDigest.isEqual(key,supplied.getBytes(StandardCharsets.UTF_8)))throw new ResponseStatusException(HttpStatus.FORBIDDEN);}
    @GetMapping("/products/{id}/variants")
    public List<Map<String,Object>> variants(@PathVariable String id,@RequestHeader("X-Internal-Api-Key") String key){auth(key);return jdbc.queryForList("SELECT v.*,COALESCE((SELECT sum(quantity) FROM inventory.inventory_reservations r WHERE r.variant_id=v.id),0) AS held FROM inventory.inventory_variants v WHERE product_id=? ORDER BY size,color",id);}
    @GetMapping("/products/{id}/movements")
    public List<InventoryRepository.Movement> movements(@PathVariable String id,@RequestParam int page,@RequestParam int size,@RequestHeader("X-Internal-Api-Key") String key){auth(key);return stock.history(id,Math.max(0,page),Math.clamp(size,1,200));}
    @GetMapping("/variants/{id}")
    public InventoryVariant variant(@PathVariable String id,@RequestHeader("X-Internal-Api-Key") String key){auth(key);return stock.findById(id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));}
    @GetMapping("/variants/{id}/active")
    public boolean active(@PathVariable String id,@RequestHeader("X-Internal-Api-Key") String key){auth(key);return stock.isActive(id);}
    @PostMapping("/variants/{id}/active")
    public void active(@PathVariable String id,@RequestBody Active input,@RequestHeader("X-Internal-Api-Key") String key){auth(key);stock.setActive(id,input.active());}
    @PostMapping("/variants")
    public void createVariant(@RequestBody InventoryVariant input,@RequestHeader("X-Internal-Api-Key") String key){auth(key);if(input.available()!=0)throw new IllegalArgumentException("New variants start at zero; use a stock adjustment");management.create(input.productId(),input.size(),input.color());}
    @PostMapping("/variants/{id}/adjust")
    public int adjust(@PathVariable String id,@RequestBody Adjustment input,@RequestHeader("X-Internal-Api-Key") String key){auth(key);return stock.adjust(id,input.delta(),input.operation(),input.actor(),input.reason(),input.warehouseId());}
    @GetMapping("/allocations/{id}")
    public FlashSaleAllocation allocation(@PathVariable String id,@RequestHeader("X-Internal-Api-Key") String key){auth(key);return allocations.findById(id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));}
    @GetMapping("/campaigns/{id}/allocated")
    public boolean allocated(@PathVariable String id,@RequestHeader("X-Internal-Api-Key") String key){auth(key);return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM flash_sale.flash_sale_allocations WHERE campaign_id=?)",Boolean.class,id));}
    @PostMapping("/allocations")
    public FlashSaleAllocation create(@RequestBody Allocation request,@RequestHeader("X-Internal-Api-Key") String key){auth(key);return allocations.createIfAbsent(request.id(),request.campaignId(),request.productId(),request.quota());}
    @PostMapping("/reservations/{id}/deadline")
    @Transactional
    public void deadline(@PathVariable String id,@RequestBody Deadline request,@RequestHeader("X-Internal-Api-Key") String key){
        auth(key);
        var rows=jdbc.queryForList("SELECT expires_at FROM inventory.reservation_batches WHERE order_id=? AND state='RESERVED' FOR UPDATE",id);
        if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.CONFLICT,"Reservation not held");
        var old=rows.getFirst().get("expires_at");
        if(old!=null && !((java.sql.Timestamp)old).toInstant().equals(request.expiresAt()))throw new ResponseStatusException(HttpStatus.CONFLICT,"Deadline already fixed");
        jdbc.update("UPDATE inventory.reservation_batches SET expires_at=? WHERE order_id=?",java.sql.Timestamp.from(request.expiresAt()),id);
    }
    @PostMapping("/reservations/{id}/confirm")
    @Transactional
    public void confirm(@PathVariable String id,@RequestHeader("X-Internal-Api-Key") String key){
        auth(key);
        var row=jdbc.queryForList("SELECT state,expires_at,payment_confirmed_at FROM inventory.reservation_batches WHERE order_id=? FOR UPDATE",id);
        if(row.isEmpty()||!"RESERVED".equals(row.getFirst().get("state")))throw new ResponseStatusException(HttpStatus.CONFLICT,"Reservation ended");
        var saved=row.getFirst();
        if(saved.get("payment_confirmed_at")!=null)return;
        if(saved.get("expires_at")==null || !((java.sql.Timestamp)saved.get("expires_at")).toInstant().isAfter(Instant.now()))throw new ResponseStatusException(HttpStatus.CONFLICT,"Reservation expired");
        jdbc.update("UPDATE inventory.reservation_batches SET payment_confirmed_at=CURRENT_TIMESTAMP WHERE order_id=?",id);
    }
    public record Allocation(String id,String campaignId,String productId,int quota){}
    public record Deadline(Instant expiresAt){}
    public record Active(boolean active){}
    public record Adjustment(int delta,String operation,String actor,String reason,String warehouseId){}
}
