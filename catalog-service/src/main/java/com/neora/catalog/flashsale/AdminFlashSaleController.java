package com.neora.catalog.flashsale;

import com.neora.catalog.product.ProductRepository;
import com.neora.shared.error.NotFoundException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import java.time.Instant;
import java.util.List;
import com.neora.catalog.flashsale.FlashSale.Offer;

@RestController
@RequestMapping("/api/v1/admin/flash-sales")
public class AdminFlashSaleController {
    private final FlashSaleRepository campaigns;
    private final FlashSaleAllocationService allocations;
    private final ProductRepository products;
    private final JdbcTemplate jdbc;
    public AdminFlashSaleController(FlashSaleRepository campaigns,FlashSaleAllocationService allocations,ProductRepository products,JdbcTemplate jdbc) {
        this.campaigns=campaigns; this.allocations=allocations; this.products=products; this.jdbc=jdbc;
    }
    @GetMapping public List<FlashSale> list() { return campaigns.findAll(); }
    @PostMapping @ResponseStatus(org.springframework.http.HttpStatus.CREATED) @Transactional
    public FlashSale create(@Valid @RequestBody Request request) {
        if(!request.endsAt().isAfter(request.startsAt())) throw new IllegalArgumentException("Khoảng thời gian không hợp lệ");
        if(request.offers().stream().map(FlashSale.Offer::productId).distinct().count()!=request.offers().size())
            throw new IllegalArgumentException("Sản phẩm không được trùng trong chiến dịch");
        for(var offer:request.offers()) validate(offer);
        var campaign=campaigns.insert(new FlashSale(null,request.title().trim(),request.startsAt(),request.endsAt(),false,request.offers()));
        if(request.active()) activate(campaign.id(),new Active(true));
        return campaigns.findById(campaign.id()).orElseThrow();
    }
    private void validate(FlashSale.Offer offer) {
        var product=products.findById(offer.productId()).orElseThrow(() -> new NotFoundException("Không tìm thấy sản phẩm"));
        if(offer.salePrice()==null || offer.salePrice().signum()<=0 || offer.salePrice().compareTo(product.price())>=0
                || offer.quota()==null || offer.quota()<1 || offer.quota()>1_000_000)
            throw new IllegalArgumentException("Giá hoặc quota Flash Sale không hợp lệ");
    }
    @PatchMapping("/{id}/active") @Transactional
    public FlashSale activate(@PathVariable String id,@RequestBody Active request) {
        jdbc.query("SELECT id FROM flash_sale.flash_sales WHERE id=? FOR UPDATE",rs -> null,id);
        var campaign=campaigns.findById(id).orElseThrow(() -> new NotFoundException("Không tìm thấy chiến dịch"));
        if(request.active()) {
            if(!campaign.endsAt().isAfter(Instant.now())) throw new IllegalArgumentException("Chiến dịch đã hết hạn");
            for(var offer:campaign.offers()) { validate(offer); allocations.allocation(campaign,offer); }
        }
        jdbc.update("UPDATE flash_sale.flash_sales SET active=? WHERE id=?",request.active(),id);
        return campaigns.findById(id).orElseThrow();
    }
    public record Request(@NotBlank String title,@NotNull Instant startsAt,@NotNull Instant endsAt,
                          @NotEmpty List<@NotNull Offer> offers,boolean active) {}
    public record Active(boolean active) {}
}
