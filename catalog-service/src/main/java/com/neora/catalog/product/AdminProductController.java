package com.neora.catalog.product;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/v1/admin/products")
public class AdminProductController {
    private final ProductRepository products;
    private final ProductManagementService management;
    public AdminProductController(ProductRepository products,ProductManagementService management) { this.products=products; this.management=management; }
    @GetMapping public List<Product> list() { return products.findAll(); }
    @GetMapping("/{id}") public Product get(@PathVariable String id) {
        return products.findById(id).orElseThrow(() -> new com.neora.shared.error.NotFoundException("Không tìm thấy sản phẩm"));
    }
    @PostMapping @ResponseStatus(org.springframework.http.HttpStatus.CREATED)
    public Product create(@Valid @RequestBody ProductManagementService.Request request) { return management.save(null,request); }
    @PutMapping("/{id}")
    public Product update(@PathVariable String id,@Valid @RequestBody ProductManagementService.Request request) { return management.save(id,request); }
}
