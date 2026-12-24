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
    private final JdbcTemplate jdbc;
    public CatalogWorkspaceController(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    private static final String QUANTITIES = """
            WITH quantities AS (
              SELECT v.product_id, count(*) AS variant_count, sum(v.available) AS available,
                sum(COALESCE(r.held,0)) AS held
              FROM inventory.inventory_variants v
              LEFT JOIN (SELECT variant_id,sum(quantity) AS held FROM inventory.inventory_reservations GROUP BY variant_id) r ON r.variant_id=v.id
              GROUP BY v.product_id
            )
            """;

    @GetMapping("/api/v1/admin/products/metrics")
    @Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
    public Object metrics(@AuthenticationPrincipal AuthenticatedUser user) {
        AdminOperations.require(user);
        var products = jdbc.queryForList(QUANTITIES + """
                SELECT p.id AS product_id,COALESCE(q.variant_count,0) AS variant_count,
                       COALESCE(q.available,0) AS available,COALESCE(q.held,0) AS held
                FROM product.products p LEFT JOIN quantities q ON q.product_id=p.id
                WHERE p.deleted_at IS NULL ORDER BY p.id
                """);
        var warehouses = jdbc.queryForList("""
                SELECT w.id,w.name,w.active,w.position,COALESCE(b.available,0) AS available,COALESCE(h.held,0) AS held
                FROM inventory.warehouses w
                LEFT JOIN (SELECT warehouse_id,sum(available) AS available FROM inventory.warehouse_balances GROUP BY warehouse_id) b ON b.warehouse_id=w.id
                LEFT JOIN (SELECT warehouse_id,sum(quantity) AS held FROM inventory.warehouse_holds GROUP BY warehouse_id) h ON h.warehouse_id=w.id
                ORDER BY w.position,w.id
                """);
        return Map.of("products",products,"warehouses",warehouses,"lowStockThreshold",threshold());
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
                jdbc.queryForObject("SELECT count(*) FROM inventory.inventory_variants WHERE product_id=? AND active",Long.class,id)==0))
            throw new com.neora.shared.error.ConflictException("Cần ảnh và biến thể đang hoạt động trước khi mở bán.");
        if(!Boolean.valueOf(input.active()).equals(row.get("active"))) {
            jdbc.update("UPDATE product.products SET active=?,updated_at=CURRENT_TIMESTAMP WHERE id=?",input.active(),id);
            AdminOperations.audit(jdbc,actor.id(),input.active()?"PRODUCT_PUBLISH":"PRODUCT_HIDE",id);
        }
        return Map.of("id",id,"active",input.active());
    }
    private int threshold() { return jdbc.queryForObject("SELECT low_stock_threshold FROM storefront.settings WHERE id=1",Integer.class); }

    @GetMapping("/api/v1/admin/warehouses/overview")
    @Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
    public Object overview(@AuthenticationPrincipal AuthenticatedUser user,@RequestParam(defaultValue="0") int page,
            @RequestParam(defaultValue="20") int size,@RequestParam(defaultValue="") String keyword,
            @RequestParam(defaultValue="ALL") Filter stockFilter) {
        AdminOperations.require(user);
        int current=Math.max(0,page), limit=Math.clamp(size,1,100), threshold=threshold();
        String from=" FROM product.products p LEFT JOIN quantities q ON q.product_id=p.id WHERE p.deleted_at IS NULL";
        var args=new ArrayList<Object>();
        String pattern=AdminSearch.pattern(keyword);
        if(!keyword.isBlank()) { from+=" AND "+AdminSearch.contains("concat_ws(' ',p.title,p.piece_number,p.brand)"); args.add(pattern); }
        if(stockFilter==Filter.EMPTY) from+=" AND COALESCE(q.available,0)=0";
        if(stockFilter==Filter.LOW) { from+=" AND COALESCE(q.available,0)>0 AND q.available<=?"; args.add(threshold); }
        var summary=jdbc.queryForMap(QUANTITIES+"SELECT count(*) AS products,COALESCE(sum(q.available),0) AS available,COALESCE(sum(q.held),0) AS held,"+
                " count(*) FILTER (WHERE COALESCE(q.available,0)=0) AS empty"+from,args.toArray());
        long count=((Number)summary.get("products")).longValue();
        args.add(limit);args.add((long)current*limit);
        var rows=jdbc.queryForList(QUANTITIES+"SELECT p.id,p.title,p.piece_number,p.image_path,p.active,COALESCE(q.available,0) AS available,COALESCE(q.held,0) AS held,COALESCE(q.variant_count,0) AS variant_count"+
                from+" ORDER BY p.title,p.id LIMIT ? OFFSET ?",args.toArray());
        String[] ids=rows.stream().map(row->row.get("id").toString()).toArray(String[]::new);
        var balances=ids.length==0?List.<Map<String,Object>>of():jdbc.queryForList("""
                SELECT v.product_id,b.warehouse_id,sum(b.available) AS available
                FROM inventory.warehouse_balances b JOIN inventory.inventory_variants v ON v.id=b.variant_id
                WHERE v.product_id=ANY(?) GROUP BY v.product_id,b.warehouse_id
                """,(Object)ids);
        rows.forEach(row->{var values=new LinkedHashMap<String,Object>();balances.stream().filter(b->b.get("product_id").equals(row.get("id"))).forEach(b->values.put(b.get("warehouse_id").toString(),b.get("available")));row.put("warehouses",values);});
        return Map.of("page",AdminOperations.page(rows,current,limit,count),"summary",summary,"lowStockThreshold",threshold,"searchScope","ALL",
                "warehouses",jdbc.queryForList("SELECT id,name,active FROM inventory.warehouses ORDER BY position,id"));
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
