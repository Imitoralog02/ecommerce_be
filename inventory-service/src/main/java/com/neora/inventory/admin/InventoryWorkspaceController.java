package com.neora.inventory.admin;

import com.neora.shared.admin.*;
import com.neora.shared.security.AuthenticatedUser;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
public class InventoryWorkspaceController {
    private final JdbcTemplate jdbc;
    public InventoryWorkspaceController(JdbcTemplate jdbc) { this.jdbc = jdbc; }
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
                FROM catalog_ref.products p LEFT JOIN quantities q ON q.product_id=p.id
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
    private int threshold() { return jdbc.queryForObject("SELECT low_stock_threshold FROM catalog_ref.settings WHERE id=1",Integer.class); }

    @GetMapping("/api/v1/admin/warehouses/overview")
    @Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
    public Object overview(@AuthenticationPrincipal AuthenticatedUser user,@RequestParam(defaultValue="0") int page,
            @RequestParam(defaultValue="20") int size,@RequestParam(defaultValue="") String keyword,
            @RequestParam(defaultValue="ALL") Filter stockFilter) {
        AdminOperations.require(user);
        int current=Math.max(0,page), limit=Math.clamp(size,1,100), threshold=threshold();
        String from=" FROM catalog_ref.products p LEFT JOIN quantities q ON q.product_id=p.id WHERE p.deleted_at IS NULL";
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
    public enum Filter { ALL,LOW,EMPTY }
}
