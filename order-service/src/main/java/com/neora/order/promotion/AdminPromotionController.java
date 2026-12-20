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
    private final PromotionRepository promotions;
    private final JdbcTemplate jdbc;
    public AdminPromotionController(PromotionRepository promotions,JdbcTemplate jdbc) { this.promotions=promotions; this.jdbc=jdbc; }
    private void admin(AuthenticatedUser user) { if(user==null || !"ADMIN".equals(user.role())) throw new AccessDeniedException("Chỉ quản trị viên được quản lý ưu đãi"); }
    @GetMapping public List<Promotion> list(@AuthenticationPrincipal AuthenticatedUser user) { admin(user); return promotions.findAll(); }
    @PostMapping @ResponseStatus(org.springframework.http.HttpStatus.CREATED)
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
        jdbc.update("UPDATE promotion.promotions SET active=? WHERE code=?",request.active(),code);
        return promotions.findById(code).orElseThrow();
    }
    public record Request(@Pattern(regexp="[A-Za-z0-9_-]{1,32}") @NotNull String code,@NotBlank String title,
                          @NotNull Promotion.DiscountType type,@NotNull @DecimalMin("0.01") BigDecimal value,
                          @DecimalMin("0") BigDecimal minSubtotal,@DecimalMin("0") BigDecimal maxDiscount,
                          Instant startsAt,Instant endsAt,boolean active,@Min(1) Integer maxTotalUses,@Min(1) Integer maxUsesPerUser) {}
    public record Active(boolean active) {}
}
