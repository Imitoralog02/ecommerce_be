package com.neora.order.promotion;

import com.neora.shared.error.NotFoundException;
import com.neora.shared.security.AuthenticatedUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Locale;

@RestController
@RequestMapping("/api/v1/admin/promotions")
public class AdminPromotionController {
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private com.neora.shared.admin.CreationRequests creates;
    private final PromotionRepository promotions;
    private final JdbcTemplate jdbc;
    public AdminPromotionController(PromotionRepository promotions,JdbcTemplate jdbc) { this.promotions=promotions; this.jdbc=jdbc; }
    private void admin(AuthenticatedUser user) { if(user==null || !"ADMIN".equals(user.role())) throw new AccessDeniedException("Chỉ quản trị viên được quản lý ưu đãi"); }
    @GetMapping public List<Promotion> list(@AuthenticationPrincipal AuthenticatedUser user) { admin(user); return promotions.findAll(); }
    @PostMapping @ResponseStatus(org.springframework.http.HttpStatus.CREATED)
    public Promotion createRequest(@AuthenticationPrincipal AuthenticatedUser user, @RequestHeader(value="Idempotency-Key",required=false) java.util.UUID key, @Valid @RequestBody Request request) {
        admin(user);
        if(key!=null && creates==null)throw new IllegalStateException("Creation tracking is not configured"); return key==null ? create(user,request) : creates.execute("promotion",user.id(),key,request,Promotion.class,()->create(user,request));
    }
    public Promotion create(@AuthenticationPrincipal AuthenticatedUser user,@Valid @RequestBody Request request) {
        admin(user);
        if(request.startsAt()!=null && request.endsAt()!=null && !request.endsAt().isAfter(request.startsAt()))
            throw new IllegalArgumentException("Khoảng thời gian không hợp lệ");
        if(request.type()==Promotion.DiscountType.PERCENT && request.value().compareTo(BigDecimal.valueOf(100))>0)
            throw new IllegalArgumentException("Giảm phần trăm không được vượt 100");
        return promotions.insert(new Promotion(request.code().trim().toUpperCase(Locale.ROOT),request.title().trim(),request.type(),request.value(),
                request.minSubtotal(),request.maxDiscount(),request.startsAt(),request.endsAt(),request.active(),request.maxTotalUses(),
                request.maxUsesPerUser(),0,Map.of(),Map.of()));
    }
    @PatchMapping("/{code}/active") @Transactional
    public Promotion active(@AuthenticationPrincipal AuthenticatedUser user,@PathVariable String code,@RequestBody Active request) {
        admin(user); code=code.trim().toUpperCase(Locale.ROOT);
        promotions.lock(code).orElseThrow(() -> new NotFoundException("Không tìm thấy ưu đãi"));
        if(jdbc.queryForObject("SELECT archived_at IS NOT NULL FROM promotion.promotions WHERE code=?",Boolean.class,code))throw new com.neora.shared.error.ConflictException("Mã đã lưu trữ");
        jdbc.update("UPDATE promotion.promotions SET active=? WHERE code=?",request.active(),code);
        return promotions.findById(code).orElseThrow();
    }
    @PutMapping("/{code}") @Transactional
    public Promotion edit(@AuthenticationPrincipal AuthenticatedUser user,@PathVariable String code,@Valid @RequestBody Request request){
        admin(user);code=code.trim().toUpperCase(Locale.ROOT);
        var old=promotions.lock(code).orElseThrow(()->new NotFoundException("Không tìm thấy ưu đãi"));
        if(old.active() || !old.claims().isEmpty() || jdbc.queryForObject("SELECT count(*) FROM ordering.orders WHERE upper(coupon_code)=?",Long.class,code)>0)throw new com.neora.shared.error.ConflictException("Chỉ sửa mã đang tắt và chưa từng gắn vào đơn; hãy tạo mã mới để giữ lịch sử");
        if(!code.equals(request.code().trim().toUpperCase(Locale.ROOT)) || request.active())throw new IllegalArgumentException("Giữ nguyên mã và lưu ở trạng thái tắt");
        if(request.startsAt()!=null && request.endsAt()!=null && !request.endsAt().isAfter(request.startsAt()))throw new IllegalArgumentException("Khoảng thời gian không hợp lệ");
        if(request.type()==Promotion.DiscountType.PERCENT && request.value().compareTo(BigDecimal.valueOf(100))>0)throw new IllegalArgumentException("Giảm phần trăm không được vượt 100");
        if(jdbc.queryForObject("SELECT archived_at IS NOT NULL FROM promotion.promotions WHERE code=?",Boolean.class,code))throw new com.neora.shared.error.ConflictException("Mã đã lưu trữ");
        jdbc.update("UPDATE promotion.promotions SET title=?,type=?,value=?,min_subtotal=?,max_discount=?,starts_at=?,ends_at=?,max_total_uses=?,max_uses_per_user=? WHERE code=?",request.title().trim(),request.type().name(),request.value(),request.minSubtotal(),request.maxDiscount(),request.startsAt()==null?null:java.sql.Timestamp.from(request.startsAt()),request.endsAt()==null?null:java.sql.Timestamp.from(request.endsAt()),request.maxTotalUses(),request.maxUsesPerUser(),code);
        com.neora.shared.admin.AdminOperations.audit(jdbc,user.id(),"PROMOTION_EDIT",code);return promotions.findById(code).orElseThrow();
    }
    @DeleteMapping("/{code}") @Transactional @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    public void archive(@AuthenticationPrincipal AuthenticatedUser user,@PathVariable String code){admin(user);code=code.trim().toUpperCase(Locale.ROOT);var old=promotions.lock(code).orElseThrow(()->new NotFoundException("Không tìm thấy ưu đãi"));if(old.active())throw new com.neora.shared.error.ConflictException("Tắt mã trước khi lưu trữ");jdbc.update("UPDATE promotion.promotions SET active=false,archived_at=COALESCE(archived_at,CURRENT_TIMESTAMP) WHERE code=?",code);com.neora.shared.admin.AdminOperations.audit(jdbc,user.id(),"PROMOTION_ARCHIVE",code);}
    public record Request(@Pattern(regexp="[A-Za-z0-9_-]{1,32}") @NotNull String code,@NotBlank String title,
                          @NotNull Promotion.DiscountType type,@NotNull @DecimalMin("0.01") BigDecimal value,
                          @DecimalMin("0") BigDecimal minSubtotal,@DecimalMin("0") BigDecimal maxDiscount,
                          Instant startsAt,Instant endsAt,boolean active,@Min(1) Integer maxTotalUses,@Min(1) Integer maxUsesPerUser) {}
    public record Active(boolean active) {}
}
