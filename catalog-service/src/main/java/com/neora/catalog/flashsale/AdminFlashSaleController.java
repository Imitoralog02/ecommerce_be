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
    @org.springframework.beans.factory.annotation.Autowired private com.neora.catalog.integration.InventoryClient remoteInventory;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private com.neora.shared.admin.CreationRequests creates;
    private final FlashSaleRepository campaigns;
    private final FlashSaleAllocationService allocations;
    private final ProductRepository products;
    private final JdbcTemplate jdbc;
    public AdminFlashSaleController(FlashSaleRepository campaigns,FlashSaleAllocationService allocations,ProductRepository products,JdbcTemplate jdbc) {
        this.campaigns=campaigns; this.allocations=allocations; this.products=products; this.jdbc=jdbc;
    }
    @GetMapping public List<FlashSale> list() { return campaigns.findAll(); }
    @PostMapping @ResponseStatus(org.springframework.http.HttpStatus.CREATED) @Transactional
    public FlashSale createRequest(@org.springframework.security.core.annotation.AuthenticationPrincipal com.neora.shared.security.AuthenticatedUser actor, @RequestHeader(value="Idempotency-Key",required=false) java.util.UUID key, @Valid @RequestBody Request request) {
        com.neora.shared.admin.AdminOperations.require(actor);
        if(key!=null && creates==null)throw new IllegalStateException("Creation tracking is not configured"); return key==null ? create(request) : creates.execute("flash-sale",actor.id(),key,request,FlashSale.class,()->create(request));
    }
    @Transactional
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
        if(jdbc.queryForObject("SELECT archived_at IS NOT NULL FROM flash_sale.flash_sales WHERE id=?",Boolean.class,id))throw new com.neora.shared.error.ConflictException("Chiến dịch đã lưu trữ");
        if(request.active()) {
            if(!campaign.endsAt().isAfter(Instant.now())) throw new IllegalArgumentException("Chiến dịch đã hết hạn");
            // Inventory refreshes committed Catalog references. Allocation is
            // initialized on the first public read/reserve after this commit.
            for(var offer:campaign.offers()) { validate(offer);  }
        }
        jdbc.update("UPDATE flash_sale.flash_sales SET active=? WHERE id=?",request.active(),id);
        return campaigns.findById(id).orElseThrow();
    }
    @PutMapping("/{id}") @Transactional
    public FlashSale edit(@org.springframework.security.core.annotation.AuthenticationPrincipal com.neora.shared.security.AuthenticatedUser actor,@PathVariable String id,@Valid @RequestBody Request request){
        jdbc.query("SELECT id FROM flash_sale.flash_sales WHERE id=? FOR UPDATE",rs->null,id);
        var old=campaigns.findById(id).orElseThrow(()->new NotFoundException("Không tìm thấy chiến dịch"));
        boolean allocated=Boolean.TRUE.equals(remoteInventory.get("/internal/inventory/campaigns/"+id+"/allocated",Boolean.class));
        if(old.active() || allocated || jdbc.queryForObject("SELECT archived_at IS NOT NULL FROM flash_sale.flash_sales WHERE id=?",Boolean.class,id))throw new com.neora.shared.error.ConflictException("Chỉ sửa nháp chưa cấp suất; chiến dịch đã chạy cần tạo bản mới");
        if(request.active() || !request.endsAt().isAfter(request.startsAt()) || request.offers().stream().map(Offer::productId).distinct().count()!=request.offers().size())throw new IllegalArgumentException("Kiểm tra thời gian, sản phẩm trùng và lưu ở trạng thái tắt");
        for(var offer:request.offers())validate(offer);
        jdbc.update("UPDATE flash_sale.flash_sales SET title=?,starts_at=?,ends_at=? WHERE id=?",request.title().trim(),java.sql.Timestamp.from(request.startsAt()),java.sql.Timestamp.from(request.endsAt()),id);
        jdbc.update("DELETE FROM flash_sale.flash_sale_offers WHERE campaign_id=?",id);int position=0;for(var offer:request.offers())jdbc.update("INSERT INTO flash_sale.flash_sale_offers(campaign_id,product_id,position,sale_price,quota) VALUES (?,?,?,?,?)",id,offer.productId(),position++,offer.salePrice(),offer.quota());com.neora.shared.admin.AdminOperations.audit(jdbc,actor.id(),"FLASH_SALE_EDIT",id);return campaigns.findById(id).orElseThrow();
    }
    @DeleteMapping("/{id}") @Transactional @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    public void archive(@org.springframework.security.core.annotation.AuthenticationPrincipal com.neora.shared.security.AuthenticatedUser actor,@PathVariable String id){jdbc.query("SELECT id FROM flash_sale.flash_sales WHERE id=? FOR UPDATE",rs->null,id);var old=campaigns.findById(id).orElseThrow(()->new NotFoundException("Không tìm thấy chiến dịch"));if(old.active())throw new com.neora.shared.error.ConflictException("Tắt chiến dịch trước khi lưu trữ");jdbc.update("UPDATE flash_sale.flash_sales SET active=false,archived_at=COALESCE(archived_at,CURRENT_TIMESTAMP) WHERE id=?",id);com.neora.shared.admin.AdminOperations.audit(jdbc,actor.id(),"FLASH_SALE_ARCHIVE",id);}
    public record Request(@NotBlank String title,@NotNull Instant startsAt,@NotNull Instant endsAt,
                          @NotEmpty List<@NotNull Offer> offers,boolean active) {}
    public record Active(boolean active) {}
}
