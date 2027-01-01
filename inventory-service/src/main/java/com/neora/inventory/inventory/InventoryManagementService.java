package com.neora.inventory.inventory;

import com.neora.inventory.reference.ProductRepository;
import com.neora.shared.error.NotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.Map;

@Service
public class InventoryManagementService {
    private final InventoryRepository inventory;
    private final ProductRepository products;
    public InventoryManagementService(InventoryRepository inventory,ProductRepository products) { this.inventory=inventory; this.products=products; }
    @Transactional
    public String create(String productId,String size,String color) {
        var product=products.findById(productId).orElseThrow(() -> new NotFoundException("Không tìm thấy sản phẩm"));
        if(!product.availableSizes().contains(size) || !product.colorNames().contains(color)) throw new IllegalArgumentException("Size/màu không thuộc sản phẩm");
        String id=inventory.findIdByVariant(productId,size,color)
                .orElseGet(() -> InventoryService.variantId(productId,size,color));
        inventory.seed(new InventoryVariant(id,productId,size,color,0,Map.of()));
        return id;
    }
    public String variant(String productId,String size,String color) {
        String id=inventory.findIdByVariant(productId,size,color)
                .orElseGet(() -> InventoryService.variantId(productId,size,color));
        inventory.findById(id).orElseThrow(() -> new NotFoundException("Không tìm thấy biến thể"));
        return id;
    }
}
