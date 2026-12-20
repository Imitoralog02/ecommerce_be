package com.neora.catalog.inventory;

import com.neora.catalog.product.Product;
import com.neora.catalog.product.ProductRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
@Order(2)
public class InventorySeeder implements CommandLineRunner {
    private final ProductRepository products;
    private final InventoryRepository inventory;
    private final int demoQuantity;

    public InventorySeeder(ProductRepository products, InventoryRepository inventory,
                           @Value("${app.inventory.demo-seed-quantity:0}") int demoQuantity) {
        if (demoQuantity < 0) throw new IllegalArgumentException("Số lượng seed tồn kho không được âm");
        this.products = products;
        this.inventory = inventory;
        this.demoQuantity = demoQuantity;
    }

    @Override
    public void run(String... args) {
        if (demoQuantity == 0) return;
        for (Product product : products.findAll()) {
            for (String size : product.availableSizes()) {
                for (String color : product.colorNames()) {
                    String id = InventoryService.variantId(product.id(), size, color);
                    inventory.seed(new InventoryVariant(id, product.id(), size, color, demoQuantity, Map.of()));
                }
            }
        }
    }
}
