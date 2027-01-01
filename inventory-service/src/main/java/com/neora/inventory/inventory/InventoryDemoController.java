package com.neora.inventory.inventory;

import com.neora.inventory.reference.ProductRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;

/** Explicit fixture operation. Disabled when demo quantity is zero (normal runtime). */
@RestController
public class InventoryDemoController {
    private final ProductRepository products;
    private final InventoryRepository inventory;
    private final int quantity;
    private final byte[] key;
    public InventoryDemoController(ProductRepository products,InventoryRepository inventory,@Value("${app.inventory.demo-seed-quantity:0}") int quantity,@Value("${app.internal-api-key}") String key){this.products=products;this.inventory=inventory;this.quantity=quantity;this.key=key.getBytes(StandardCharsets.UTF_8);}
    @PostMapping("/internal/inventory/demo-seed")
    @Transactional
    public void seed(@RequestHeader("X-Internal-Api-Key") String supplied){
        if(quantity<=0||quantity>1000000||!MessageDigest.isEqual(key,supplied.getBytes(StandardCharsets.UTF_8)))throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        for(var product:products.findAll())for(String size:product.availableSizes())for(String color:product.colorNames()){
            if(inventory.findIdByVariant(product.id(),size,color).isPresent())continue;
            String id=InventoryService.variantId(product.id(),size,color);
            inventory.seed(new InventoryVariant(id,product.id(),size,color,0,Map.of()));
            inventory.adjust(id,quantity,"DEMO_SEED:"+id,"explicit-demo-seed","Initial stock for isolated demo fixture");
        }
    }
}
