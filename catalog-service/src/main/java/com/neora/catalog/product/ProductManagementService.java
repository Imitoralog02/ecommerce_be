package com.neora.catalog.product;

import com.neora.shared.error.ConflictException;
import com.neora.shared.error.NotFoundException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;

@Service
public class ProductManagementService {
    private final ProductRepository products;
    @org.springframework.beans.factory.annotation.Autowired private com.neora.catalog.integration.InventoryClient remoteInventory;
    private final JdbcTemplate jdbc;
    public ProductManagementService(ProductRepository products,JdbcTemplate jdbc) { this.products=products; this.jdbc=jdbc; }
    @Transactional
    public Product save(String id,Request request) {
        Product old=id==null ? null:products.findById(id).orElseThrow(() -> new NotFoundException("Không tìm thấy sản phẩm"));
        if(old!=null) jdbc.query("SELECT id FROM product.products WHERE id=? FOR UPDATE",rs -> null,id);
        var categories=jdbc.queryForList("SELECT name FROM storefront.categories WHERE name=? FOR SHARE",request.category().trim());
        if(categories.isEmpty())throw new IllegalArgumentException("Tạo danh mục trước khi gắn sản phẩm");
        String image=request.imagePath();
        if(image!=null && !image.isBlank()) {
            if(image.startsWith("/api/v1/catalog-images/")) {
                if(jdbc.queryForList("SELECT id FROM storefront.images WHERE id=? AND NOT archived FOR SHARE",image.substring("/api/v1/catalog-images/".length())).isEmpty())throw new NotFoundException("Ảnh catalog không tồn tại hoặc đã ẩn");
            } else if(!image.startsWith("assets/") && !image.startsWith("https://") && !image.startsWith("http://"))throw new IllegalArgumentException("Chỉ dùng ảnh catalog công khai hoặc asset");
        }
        if(new HashSet<>(request.sizes()).size()!=request.sizes().size()
                || request.colors().stream().map(Color::name).distinct().count()!=request.colors().size())
            throw new IllegalArgumentException("Size/màu không được trùng");
        if(request.active() && (old==null || request.imagePath()==null || request.imagePath().isBlank()
                || remoteInventory.active(id)==0))
            throw new ConflictException("Tạo sản phẩm nháp, thêm biến thể và ảnh trước khi mở bán");
        if(old!=null && jdbc.queryForObject("""
                SELECT count(*) FROM flash_sale.flash_sale_offers o JOIN flash_sale.flash_sales c ON c.id=o.campaign_id
                WHERE o.product_id=? AND c.active AND c.ends_at>CURRENT_TIMESTAMP AND o.sale_price>=?
                """,Long.class,id,request.price())>0)
            throw new ConflictException("Giá thường phải cao hơn các giá Flash Sale còn hiệu lực");
        if(old!=null) for(var variant:remoteInventory.variants(id)) {
            if(!request.sizes().contains(variant.get("size")) || request.colors().stream().noneMatch(c->c.name().equals(variant.get("color"))))
                throw new ConflictException("Size/màu còn được biến thể tồn kho sử dụng");
        }
        Instant now=Instant.now();
        return products.save(new Product(id,request.pieceNumber().trim(),request.title().trim(),request.brand().trim(),
                request.subCategory(),request.category().trim(),request.price(),request.originalPrice(),request.composition(),request.description(),
                request.sizes(),request.colors().stream().map(Color::code).toList(),request.colors().stream().map(Color::name).toList(),
                request.imageType(),request.imagePath(),request.tag(),request.heroPiece(),old==null ? 0:old.rating(),
                old==null ? 0:old.reviewCount(),old==null ? 0:old.soldCount(),request.active(),old==null ? now:old.createdAt(),now));
    }
    public record Color(@NotBlank String name,@Pattern(regexp="^#[0-9A-Fa-f]{6}([0-9A-Fa-f]{2})?$") @NotNull String code) {}
    public record Request(@NotBlank String pieceNumber,@NotBlank String title,@NotBlank String brand,
                          String subCategory,@NotBlank String category,@NotNull @DecimalMin("0.01") BigDecimal price,
                          @DecimalMin("0") BigDecimal originalPrice,String composition,String description,
                          @NotEmpty List<@NotBlank String> sizes,@NotEmpty List<@Valid Color> colors,
                          String imageType,String imagePath,String tag,boolean heroPiece,boolean active) {}
}
