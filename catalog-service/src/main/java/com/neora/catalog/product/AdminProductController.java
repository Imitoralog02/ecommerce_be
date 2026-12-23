package com.neora.catalog.product;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/v1/admin/products")
public class AdminProductController {
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private com.neora.shared.admin.CreationRequests creates;
    private final ProductRepository products;
    private final ProductManagementService management;
    public AdminProductController(ProductRepository products,ProductManagementService management) { this.products=products; this.management=management; }
    @GetMapping public List<Product> list() { return products.findAll(); }
    @GetMapping("/{id}") public Product get(@PathVariable String id) {
        return products.findById(id).orElseThrow(() -> new com.neora.shared.error.NotFoundException("Không tìm thấy sản phẩm"));
    }
    @PostMapping @ResponseStatus(org.springframework.http.HttpStatus.CREATED)
    public Product create(@org.springframework.security.core.annotation.AuthenticationPrincipal com.neora.shared.security.AuthenticatedUser actor, @RequestHeader(value="Idempotency-Key",required=false) java.util.UUID key, @Valid @RequestBody ProductManagementService.Request request) {
        com.neora.shared.admin.AdminOperations.require(actor);
        if (key==null) return management.save(null,request);
        if(creates==null)throw new IllegalStateException("Creation tracking is not configured");
        return creates.execute("product",actor.id(),key,request,Product.class,()->management.save(null,request));
    }
    @PutMapping("/{id}")
    public Product update(@PathVariable String id,@Valid @RequestBody ProductManagementService.Request request) { return management.save(id,request); }
}
