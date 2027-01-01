package com.neora.inventory.admin;

import com.neora.shared.admin.AdminOperations;
import com.neora.shared.admin.AdminSearch;
import org.springframework.transaction.annotation.Isolation;
import com.neora.shared.error.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Repository
public class WarehouseRepository {
    private final JdbcTemplate jdbc;
    public WarehouseRepository(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public List<Map<String,Object>> list(){return jdbc.queryForList("SELECT * FROM inventory.warehouses ORDER BY position,id");}
    @Transactional
    public Map<String,Object> save(String id,WarehouseController.Edit input,String actor) {
        if(id==null) {
            id=UUID.randomUUID().toString();
            jdbc.update("INSERT INTO inventory.warehouses(id,name,address,position,active) VALUES (?,?,?,?,?)",id,input.name().trim(),input.address().trim(),input.position(),input.active());
        } else {
            require(id,true);
            if(!input.active() && (id.equals("default") || jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM inventory.warehouse_balances WHERE warehouse_id=? AND available>0) OR EXISTS(SELECT 1 FROM inventory.warehouse_holds WHERE warehouse_id=?)",Boolean.class,id,id))) {
                throw new ConflictException("Kho mặc định hoặc kho còn hàng/đang giữ hàng không được ngừng hoạt động.");
            }
            jdbc.update("UPDATE inventory.warehouses SET name=?,address=?,position=?,active=? WHERE id=?",input.name().trim(),input.address().trim(),input.position(),input.active(),id);
        }
        AdminOperations.audit(jdbc,actor,"WAREHOUSE_SAVE",id);
        return require(id,false);
    }
    private Map<String,Object> require(String id,boolean lock) {
        return jdbc.queryForList("SELECT * FROM inventory.warehouses WHERE id=?"+(lock?" FOR UPDATE":""),id).stream().findFirst().orElseThrow(()->new NotFoundException("Không tìm thấy kho."));
    }
    public List<Map<String,Object>> stock(String id,String product,int page) {
        require(id,false);
        String filter=product==null || product.isBlank()?"":" AND v.product_id=?";
        var args=new ArrayList<Object>();args.add(id);if(!filter.isEmpty())args.add(product);args.add((long)Math.max(0,page)*100);
        return jdbc.queryForList("""
                SELECT v.id AS variant_id,v.product_id,p.title,v.size,v.color,v.active,
                COALESCE(b.available,0) AS available,
                COALESCE((SELECT sum(h.quantity) FROM inventory.warehouse_holds h WHERE h.warehouse_id=? AND h.variant_id=v.id),0) AS held
                FROM inventory.inventory_variants v JOIN catalog_ref.products p ON p.id=v.product_id
                LEFT JOIN inventory.warehouse_balances b ON b.variant_id=v.id AND b.warehouse_id=?
                WHERE p.deleted_at IS NULL
                """+filter+" ORDER BY p.title,v.id LIMIT 100 OFFSET ?",concat(id,args));
    }
    public record StockSummary(long variants, long available, long held, long empty) {}
    public record StockPage(List<Map<String,Object>> content, int page, int size, long totalElements,
                            int totalPages, StockSummary summary, String searchScope) {}
    public enum StockFilter { ALL, HELD, EMPTY, LOW }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public StockPage searchStock(String id, String product, int page, int size, String keyword, StockFilter stockFilter) {
        require(id, false);
        int safePage = Math.max(0, page), safeSize = Math.min(100, Math.max(1, size));
        var args = new ArrayList<Object>();
        args.add(id); args.add(id);
        String from = """
                FROM inventory.inventory_variants v
                JOIN catalog_ref.products p ON p.id = v.product_id
                LEFT JOIN inventory.warehouse_balances b ON b.variant_id = v.id AND b.warehouse_id = ?
                LEFT JOIN (SELECT variant_id, sum(quantity) AS held FROM inventory.warehouse_holds
                           WHERE warehouse_id = ? GROUP BY variant_id) h ON h.variant_id = v.id
                WHERE p.deleted_at IS NULL
                """;
        String pattern = AdminSearch.pattern(keyword);
        if (product != null && !product.isBlank()) { from += " AND v.product_id = ?"; args.add(product); }
        if (keyword != null && !keyword.isBlank()) {
            from += " AND " + AdminSearch.contains("concat_ws(' ', p.title, p.piece_number, v.size, v.color)");
            args.add(pattern);
        }
        if (stockFilter == StockFilter.HELD) from += " AND COALESCE(h.held, 0) > 0";
        if (stockFilter == StockFilter.EMPTY) from += " AND COALESCE(b.available, 0) = 0";
        if (stockFilter == StockFilter.LOW) from += " AND COALESCE(b.available,0)>0 AND b.available<=(SELECT low_stock_threshold FROM storefront.settings WHERE id=1)";
        StockSummary summary = jdbc.queryForObject("""
                SELECT count(*) AS variants, COALESCE(sum(COALESCE(b.available, 0)), 0) AS available,
                       COALESCE(sum(COALESCE(h.held, 0)), 0) AS held,
                       count(*) FILTER (WHERE COALESCE(b.available, 0) = 0) AS empty
                """ + from, (rs, row) -> new StockSummary(rs.getLong("variants"), rs.getLong("available"),
                        rs.getLong("held"), rs.getLong("empty")), args.toArray());
        args.add(safeSize); args.add((long) safePage * safeSize);
        var content = jdbc.queryForList("""
                SELECT v.id AS variant_id, v.product_id, p.title, p.piece_number, v.size, v.color, v.active,
                       COALESCE(b.available, 0) AS available, COALESCE(h.held, 0) AS held
                """ + from + " ORDER BY p.title, v.id LIMIT ? OFFSET ?", args.toArray());
        return new StockPage(content, safePage, safeSize, summary.variants(),
                summary.variants() == 0 ? 0 : (int) ((summary.variants() + safeSize - 1) / safeSize), summary, "ALL");
    }

    private Object[] concat(Object first,List<Object> rest){var args=new ArrayList<Object>();args.add(first);args.addAll(rest);return args.toArray();}
    public List<Map<String,Object>> history(String warehouse,int page) {
        String where=warehouse==null || warehouse.isBlank()?"":" WHERE m.warehouse_id=?";
        Object[] args=where.isEmpty()?new Object[]{(long)Math.max(0,page)*100}:new Object[]{warehouse,(long)Math.max(0,page)*100};
        return jdbc.queryForList("SELECT m.*,w.name AS warehouse_name,v.product_id,v.size,v.color,p.title FROM inventory.warehouse_movements m JOIN inventory.warehouses w ON w.id=m.warehouse_id JOIN inventory.inventory_variants v ON v.id=m.variant_id JOIN catalog_ref.products p ON p.id=v.product_id"+where+" ORDER BY m.occurred_at DESC,m.id LIMIT 100 OFFSET ?",args);
    }
    @Transactional
    public Map<String,Object> transfer(WarehouseController.Transfer input,String actor,UUID key) {
        if(input.sourceId().equals(input.destinationId()))throw new IllegalArgumentException("Chọn hai kho khác nhau.");
        if(jdbc.queryForList("SELECT id FROM inventory.inventory_variants WHERE id=? FOR UPDATE",input.variantId()).isEmpty())throw new NotFoundException("Không tìm thấy biến thể.");
        // Consistent lock order also serializes transfer versus reserve/adjust.
        var ids=List.of(input.sourceId(),input.destinationId()).stream().sorted().toList();
        for(String id:ids){var rows=jdbc.queryForList("SELECT active FROM inventory.warehouses WHERE id=? FOR SHARE",id);if(rows.isEmpty())throw new NotFoundException("Không tìm thấy kho.");if(!Boolean.TRUE.equals(rows.getFirst().get("active")))throw new ConflictException("Kho phải đang hoạt động.");jdbc.update("INSERT INTO inventory.warehouse_balances(warehouse_id,variant_id,available) VALUES (?,?,0) ON CONFLICT DO NOTHING",id,input.variantId());}
        var source=jdbc.queryForMap("SELECT available FROM inventory.warehouse_balances WHERE warehouse_id=? AND variant_id=? FOR UPDATE",input.sourceId(),input.variantId());
        if(((Number)source.get("available")).longValue()<input.quantity())throw new ConflictException("Kho nguồn không đủ hàng khả dụng; hàng đang giữ cho đơn không được chuyển.");
        jdbc.query("SELECT set_config('app.stock_actor',?,true)",rs->null,actor);
        jdbc.update("UPDATE inventory.warehouse_balances SET available=available-? WHERE warehouse_id=? AND variant_id=?",input.quantity(),input.sourceId(),input.variantId());
        jdbc.update("UPDATE inventory.warehouse_balances SET available=available+? WHERE warehouse_id=? AND variant_id=?",input.quantity(),input.destinationId(),input.variantId());
        jdbc.query("SELECT inventory.warehouse_movement(?,?,NULL,'TRANSFER_OUT',?,?,?,?)",rs->null,input.sourceId(),input.variantId(),input.quantity(),-input.quantity(),key.toString(),input.reason().trim());
        jdbc.query("SELECT inventory.warehouse_movement(?,?,NULL,'TRANSFER_IN',?,?,?,?)",rs->null,input.destinationId(),input.variantId(),input.quantity(),input.quantity(),key.toString(),input.reason().trim());
        AdminOperations.audit(jdbc,actor,"WAREHOUSE_TRANSFER",key.toString());
        return Map.of("id",key.toString(),"variantId",input.variantId(),"quantity",input.quantity(),"sourceId",input.sourceId(),"destinationId",input.destinationId());
    }
}

