package com.neora.catalog.product;

import com.neora.catalog.flashsale.FlashSaleService;
import com.neora.shared.error.NotFoundException;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

@Service
public class CatalogService {
    private final ProductRepository products;
    private final FlashSaleService flashSales;

    public CatalogService(ProductRepository products, FlashSaleService flashSales) {
        this.products = products;
        this.flashSales = flashSales;
    }

    public PageResponse search(String keyword, String category, int page, int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(100, Math.max(1, size));
        var result = products.searchPage(keyword, category, safePage, safeSize);
        long total = result.totalElements();
        List<ProductResponse> content = flashSales.priceAll(result.content());
        return new PageResponse(content, safePage, safeSize, total,
                total == 0 ? 0 : (int) Math.ceil((double) total / safeSize));
    }

    public ProductResponse get(String id) {
        return flashSales.price(products.findById(id).filter(Product::active)
                .orElseThrow(() -> new NotFoundException("Không tìm thấy sản phẩm")));
    }

    public List<ProductResponse> featured(int size) {
        List<Product> featured = products.findByActiveTrueOrderByCreatedAtDesc().stream()
                .sorted((left, right) -> Boolean.compare(right.heroPiece(), left.heroPiece()))
                .limit(Math.min(20, Math.max(1, size))).toList();
        return flashSales.priceAll(featured);
    }

    public List<CategoryResponse> categories() {
        var definitions=products.categoryDefinitions();
        if(!definitions.isEmpty()) {
            var counts=products.findByActiveTrueOrderByCreatedAtDesc().stream().collect(java.util.stream.Collectors.groupingBy(Product::category,java.util.stream.Collectors.counting()));
            return definitions.stream().filter(row -> Boolean.TRUE.equals(row.get("visible"))).map(row -> new CategoryResponse((String)row.get("name"),counts.getOrDefault((String)row.get("name"),0L))).toList();
        }
        return products.findByActiveTrueOrderByCreatedAtDesc().stream()
                .collect(java.util.stream.Collectors.groupingBy(Product::category, java.util.stream.Collectors.counting()))
                .entrySet().stream().sorted(Map.Entry.comparingByKey())
                .map(entry -> new CategoryResponse(entry.getKey(), entry.getValue())).toList();
    }

    public record PageResponse(List<ProductResponse> content, int page, int size, long totalElements, int totalPages) {}
    public record CategoryResponse(String name, long productCount) {}
}
