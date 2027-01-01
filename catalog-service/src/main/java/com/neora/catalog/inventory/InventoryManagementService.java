package com.neora.catalog.inventory;

import com.neora.catalog.product.ProductRepository;
import com.neora.shared.error.NotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.Map;

@Service
public class InventoryManagementService {
    private final InventoryRepository inventory;
    private final ProductRepository products;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;
    public InventoryManagementService(InventoryRepository inventory,ProductRepository products,org.springframework.jdbc.core.JdbcTemplate jdbc) { this.inventory=inventory; this.products=products; this.jdbc=jdbc; }
    @Transactional
    public String create(String productId,String size,String color) {
        jdbc.query("SELECT id FROM product.products WHERE id=? FOR UPDATE",rs->null,productId);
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
