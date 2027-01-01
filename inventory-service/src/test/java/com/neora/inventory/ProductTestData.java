package com.neora.inventory;

import com.neora.inventory.reference.Product;
import com.neora.inventory.reference.ProductRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;

final class ProductTestData {
    static void insert(JdbcTemplate jdbc, String id) {
        var products = new ProductRepository(jdbc);
        if (products.findById(id).isEmpty()) products.save(product(id));
    }

    static Product product(String id) {
        Instant now = Instant.parse("2026-12-01T00:00:00Z");
        return new Product(id, id, "Áo thử nghiệm " + id, "NÉORA", "Áo", "Áo", new BigDecimal("123456.78"),
                new BigDecimal("150000.90"), "Cotton", "Mô tả đầy đủ", List.of("M", "L"),
                List.of("#000000", "#FFFFFF"), List.of("Black", "White"), "shirt", "assets/test.jpg", "MỚI",
                true, 4.8, 12, 25, true, now, now);
    }
}
