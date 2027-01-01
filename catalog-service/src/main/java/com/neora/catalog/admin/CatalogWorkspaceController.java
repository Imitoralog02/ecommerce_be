package com.neora.catalog.admin;

import com.neora.shared.admin.*;
import com.neora.shared.security.AuthenticatedUser;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
public class CatalogWorkspaceController {
    @org.springframework.beans.factory.annotation.Autowired private com.neora.catalog.integration.InventoryClient remoteInventory;
    private final JdbcTemplate jdbc;
    public CatalogWorkspaceController(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @GetMapping("/api/v1/admin/products/metrics")
    @Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
    public Object metrics(@AuthenticationPrincipal AuthenticatedUser user) {
        AdminOperations.require(user);
        return remoteInventory.forwardCurrentBody();
    }
    public record Publication(boolean active) {}
    @PatchMapping("/api/v1/admin/products/{id}/publication")
    @Transactional
    public Object publication(@AuthenticationPrincipal AuthenticatedUser actor,@PathVariable String id,@RequestBody Publication input) {
        AdminOperations.require(actor);
        var rows=jdbc.queryForList("SELECT id,image_path,active FROM product.products WHERE id=? AND deleted_at IS NULL FOR UPDATE",id);
        if(rows.isEmpty())throw new com.neora.shared.error.NotFoundException("Không tìm thấy sản phẩm.");
        var row=rows.getFirst();
        if(input.active() && (row.get("image_path")==null || row.get("image_path").toString().isBlank() ||
                remoteInventory.active(id)==0))
            throw new com.neora.shared.error.ConflictException("Cần ảnh và biến thể đang hoạt động trước khi mở bán.");
        if(!Boolean.valueOf(input.active()).equals(row.get("active"))) {
            jdbc.update("UPDATE product.products SET active=?,updated_at=CURRENT_TIMESTAMP WHERE id=?",input.active(),id);
            AdminOperations.audit(jdbc,actor.id(),input.active()?"PRODUCT_PUBLISH":"PRODUCT_HIDE",id);
        }
        return Map.of("id",id,"active",input.active());
    }

    @GetMapping("/api/v1/admin/warehouses/overview")
    @Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
    public Object overview(@AuthenticationPrincipal AuthenticatedUser user,@RequestParam(defaultValue="0") int page,
            @RequestParam(defaultValue="20") int size,@RequestParam(defaultValue="") String keyword,
            @RequestParam(defaultValue="ALL") Filter stockFilter) {
        AdminOperations.require(user);
        return remoteInventory.forwardCurrentBody();
    }
    public record BannerOrder(List<String> before,List<String> after) {}
    @PutMapping("/api/v1/admin/banners/order")
    @Transactional
    public void orderBanners(@AuthenticationPrincipal AuthenticatedUser user,@RequestBody BannerOrder input) {
        AdminOperations.require(user);
        if(input.before()==null||input.after()==null||input.after().size()>10000||input.after().stream().anyMatch(Objects::isNull)||new HashSet<>(input.after()).size()!=input.after().size())throw new IllegalArgumentException("Danh sách banner không hợp lệ.");
        jdbc.execute("LOCK TABLE storefront.banners IN SHARE ROW EXCLUSIVE MODE");
        var actual=jdbc.query("SELECT id FROM storefront.banners ORDER BY position,id",(rs,n)->rs.getString(1));
        if(!actual.equals(input.before())||!new HashSet<>(actual).equals(new HashSet<>(input.after())))throw new com.neora.shared.error.ConflictException("Danh sách banner đã thay đổi. Tải lại trước khi sắp xếp.");
        for(int index=0;index<input.after().size();index++)jdbc.update("UPDATE storefront.banners SET position=?,updated_at=CURRENT_TIMESTAMP WHERE id=?",index,input.after().get(index));
        AdminOperations.audit(jdbc,user.id(),"BANNER_REORDER","all");
    }
    @PatchMapping("/api/v1/admin/banners/{id}/state")
    @Transactional
    public void bannerState(@AuthenticationPrincipal AuthenticatedUser user,@PathVariable String id,@RequestBody Publication input) {
        AdminOperations.require(user);
        if(jdbc.update("UPDATE storefront.banners SET active=?,updated_at=CURRENT_TIMESTAMP WHERE id=?",input.active(),id)==0)throw new com.neora.shared.error.NotFoundException("Không tìm thấy banner.");
        AdminOperations.audit(jdbc,user.id(),input.active()?"BANNER_ENABLE":"BANNER_DISABLE",id);
    }
    public enum Filter { ALL,LOW,EMPTY }
}
