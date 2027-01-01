package com.neora.catalog.legacy;
import com.neora.catalog.inventory.InventoryService;
import com.neora.catalog.inventory.InventoryVariant;

import com.neora.shared.error.ConflictException;
import com.neora.shared.error.NotFoundException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Optional;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

@Repository
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="app.inventory.remote-enabled",havingValue="false",matchIfMissing=true)
public class InventoryRepository {
    private final JdbcTemplate jdbc;

    public InventoryRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public void lockOrder(String orderId) {
        jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))", rs -> null, "inventory:" + orderId);
    }

    public boolean prepareBatch(String orderId, String fingerprint, List<InventoryService.Line> lines, String action) {
        var batches = jdbc.queryForList("SELECT * FROM inventory.reservation_batches WHERE order_id=? FOR UPDATE", orderId);
        if (batches.isEmpty()) {
            if (action.equals("FINALIZED")) throw new ConflictException("Đơn chưa giữ hàng");
            jdbc.update("INSERT INTO inventory.reservation_batches(order_id,state,lines_fingerprint) VALUES (?,'RESERVED',?)",
                    orderId, fingerprint);
            return true;
        }
        Map<String,Object> batch = batches.getFirst();
        String saved = (String) batch.get("lines_fingerprint");
        String state = (String) batch.get("state");
        if (saved != null && !saved.equals(fingerprint)) throw new ConflictException("Nội dung giữ hàng không khớp với đơn gốc");
        if (!state.equals("RESERVED")) {
            if (state.equals(action)) return false;
            throw new ConflictException("Yêu cầu giữ hàng đã kết thúc: " + state);
        }
        if (saved == null) {
            Map<String,Integer> expectedStock = new TreeMap<>();
            Map<String,Integer> expectedSale = new TreeMap<>();
            for (var line : lines) {
                expectedStock.put(findIdByVariant(line.productId(),line.size(),line.color())
                        .orElseGet(() -> InventoryService.variantId(line.productId(),line.size(),line.color())),line.quantity());
                if (line.flashSaleId()!=null) expectedSale.merge(line.flashSaleId()+":"+line.productId(),line.quantity(),Integer::sum);
            }
            Map<String,Integer> actualStock = new TreeMap<>();
            Map<String,Integer> actualSale = new TreeMap<>();
            jdbc.query("SELECT variant_id,quantity FROM inventory.inventory_reservations WHERE order_id=?",
                    (rs,row) -> actualStock.put(rs.getString(1),rs.getInt(2)),orderId);
            jdbc.query("SELECT allocation_id,quantity FROM flash_sale.flash_sale_reservations WHERE order_id=?",
                    (rs,row) -> actualSale.put(rs.getString(1),rs.getInt(2)),orderId);
            if ((!actualStock.isEmpty() || !actualSale.isEmpty())
                    && (!expectedStock.equals(actualStock) || !expectedSale.equals(actualSale))) {
                throw new ConflictException("Lượt giữ hàng cũ không khớp; cần đối soát, không tự thay đổi tồn kho");
            }
            jdbc.update("UPDATE inventory.reservation_batches SET lines_fingerprint=? WHERE order_id=?",fingerprint,orderId);
        }
        // A committed batch already contains the full request; retry must not revalidate
        // a campaign/product which may have expired or been disabled since acceptance.
        return !action.equals("RESERVED") || !Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM inventory.inventory_reservations WHERE order_id=?)",Boolean.class,orderId));
    }

    public void closeBatch(String orderId, String state) {
        if(Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM inventory.inventory_reservations WHERE order_id=?)
                    OR EXISTS(SELECT 1 FROM flash_sale.flash_sale_reservations WHERE order_id=?)
                """,Boolean.class,orderId,orderId))) throw new ConflictException("Đơn còn lượt giữ chưa khớp; cần đối soát trước khi đóng");
        jdbc.update("UPDATE inventory.reservation_batches SET state=?,updated_at=CURRENT_TIMESTAMP WHERE order_id=?",state,orderId);
    }

    private void movementContext(String orderId, String kind, String operation, String actorType, String actor, String reason) {
        jdbc.query("SELECT set_config('app.stock_order',?,true),set_config('app.stock_kind',?,true),"
                        + "set_config('app.stock_operation',?,true),set_config('app.stock_actor_type',?,true),"
                        + "set_config('app.stock_actor',?,true),set_config('app.stock_reason',?,true)",
                rs -> null,orderId == null ? "" : orderId,kind,operation,actorType,actor,reason);
    }

    public List<Movement> history(String productId,int page,int size) {
        return jdbc.query("""
                SELECT m.* FROM inventory.stock_movements m JOIN inventory.inventory_variants v ON v.id=m.variant_id
                WHERE v.product_id=? ORDER BY m.occurred_at DESC,m.id LIMIT ? OFFSET ?
                """,(rs,row) -> new Movement(rs.getString("id"),rs.getString("variant_id"),rs.getString("order_id"),
                rs.getString("operation_key"),rs.getString("kind"),rs.getInt("quantity"),rs.getInt("delta_available"),
                rs.getInt("available_after"),rs.getString("actor_type"),rs.getString("actor_id"),rs.getString("reason"),
                rs.getTimestamp("occurred_at").toInstant()),productId,size,(long)page*size);
    }
    public record Movement(String id,String variantId,String orderId,String operationKey,String kind,int quantity,
                           int deltaAvailable,int availableAfter,String actorType,String actorId,String reason,java.time.Instant occurredAt) {}

    public List<Map<String,Object>> variants(String productId) {
        return jdbc.queryForList("SELECT * FROM inventory.inventory_variants WHERE product_id=? ORDER BY size,color",productId);
    }

    @Transactional
    public int adjust(String variantId,int delta,String operation,String actor,String reason) {
        return adjust(variantId,delta,operation,actor,reason,"default");
    }

    @Transactional
    public int adjust(String variantId, int delta, String operation, String actor, String reason,String warehouseId) {
        warehouseId=warehouseId==null || warehouseId.isBlank()?"default":warehouseId;
        InventoryVariant stock = find(variantId,true).orElseThrow(() -> new NotFoundException("Không tìm thấy biến thể"));
        var previous = jdbc.queryForList("SELECT * FROM inventory.stock_movements WHERE operation_key=?",operation);
        if (!previous.isEmpty()) {
            var old = previous.getFirst();
            if (!variantId.equals(old.get("variant_id")) || ((Number)old.get("delta_available")).intValue()!=delta
                    || !actor.equals(old.get("actor_id")) || !reason.equals(old.get("reason")))
                throw new ConflictException("Khóa nhập kho đã dùng cho nội dung khác");
            var warehouse=jdbc.queryForList("SELECT warehouse_id FROM inventory.warehouse_movements WHERE operation_key=? AND variant_id=? AND delta_available<>0",operation,variantId);
            if(warehouse.isEmpty() ? !warehouseId.equals("default") : !warehouseId.equals(warehouse.getFirst().get("warehouse_id")))throw new ConflictException("Mã điều chỉnh đã được dùng tại kho khác");
            return stock.available();
        }
        if (delta==0 || (long)stock.available()+delta<0 || (long)stock.available()+delta>Integer.MAX_VALUE)
            throw new IllegalArgumentException("Số lượng điều chỉnh không hợp lệ");
        var warehouse=jdbc.queryForList("SELECT id FROM inventory.warehouses WHERE id=? AND active FOR SHARE",warehouseId);
        if(warehouse.isEmpty())throw new NotFoundException("Kho không tồn tại hoặc đã ngừng hoạt động");
        long available=jdbc.queryForObject("SELECT COALESCE((SELECT available FROM inventory.warehouse_balances WHERE variant_id=? AND warehouse_id=?),0)",Long.class,variantId,warehouseId);
        if(available+delta<0)throw new ConflictException("Kho đã chọn không đủ hàng khả dụng");
        jdbc.query("SELECT set_config('app.stock_warehouse',?,true)",rs->null,warehouseId);
        movementContext(null,delta>0 ? "RECEIPT":"ADJUSTMENT",operation,"ADMIN",actor,reason);
        jdbc.update("UPDATE inventory.inventory_variants SET available=available+? WHERE id=?",delta,variantId);
        return stock.available()+delta;
    }

    public boolean isActive(String id) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT COALESCE((SELECT active FROM inventory.inventory_variants WHERE id=?),false)",Boolean.class,id));
    }

    public void setActive(String id, boolean active) {
        if(jdbc.update("UPDATE inventory.inventory_variants SET active=? WHERE id=?",active,id)!=1)
            throw new NotFoundException("Không tìm thấy biến thể");
    }

    public Optional<InventoryVariant> findById(String id) { return find(id, false); }

    // Imported stock can have an opaque ID. The unique business key is the
    // product/size/color tuple, not the format of its surrogate identifier.
    public Optional<String> findIdByVariant(String productId, String size, String color) {
        return jdbc.query("SELECT id FROM inventory.inventory_variants WHERE product_id=? AND size=? AND color=?",
                (rs, row) -> rs.getString("id"), productId, size, color).stream().findFirst();
    }

    private Optional<InventoryVariant> find(String id, boolean lock) {
        return jdbc.query("SELECT * FROM inventory.inventory_variants WHERE id = ?" + (lock ? " FOR UPDATE" : ""),
                (rs, row) -> new InventoryVariant(rs.getString("id"), rs.getString("product_id"),
                        rs.getString("size"), rs.getString("color"), rs.getInt("available"),
                        new LinkedHashMap<>()), id).stream().findFirst().map(stock -> {
            jdbc.query("SELECT order_id, quantity FROM inventory.inventory_reservations WHERE variant_id = ?",
                    (rs, row) -> stock.reservations().put(rs.getString("order_id"), rs.getInt("quantity")), id);
            return stock;
        });
    }

    public void seed(InventoryVariant stock) {
        jdbc.update("""
                INSERT INTO inventory.inventory_variants (id, product_id, size, color, available) VALUES (?, ?, ?, ?, ?)
                ON CONFLICT DO NOTHING
                """, stock.id(), stock.productId(), stock.size(), stock.color(), stock.available());
    }

    @Transactional
    public void reserve(String id, String orderId, int quantity) {
        lockOrder(orderId);
        jdbc.update("INSERT INTO inventory.reservation_batches(order_id,state) VALUES (?,'RESERVED') ON CONFLICT DO NOTHING",orderId);
        String state=jdbc.queryForObject("SELECT state FROM inventory.reservation_batches WHERE order_id=? FOR UPDATE",String.class,orderId);
        if (!"RESERVED".equals(state)) throw new ConflictException("Đơn đã kết thúc giữ hàng");
        InventoryVariant stock = find(id, true)
                .orElseThrow(() -> new ConflictException("Sản phẩm đã hết hàng hoặc không đủ số lượng"));
        Integer held = stock.reservations().get(orderId);
        if (held != null) {
            if (held == quantity) return;
            throw new ConflictException("Đơn hàng đã giữ số lượng khác cho biến thể sản phẩm");
        }
        if (stock.available() < quantity) throw new ConflictException("Sản phẩm đã hết hàng hoặc không đủ số lượng");
        if (!isActive(id)) throw new ConflictException("Biến thể đã ngừng bán");
        movementContext(orderId,"RESERVE","RESERVE:"+orderId+":"+id,"SYSTEM","order-worker","Reserve order stock");
        jdbc.query("SELECT inventory.reserve_warehouse_stock(?,?,?)",rs->null,id,orderId,quantity);
        jdbc.update("UPDATE inventory.inventory_variants SET available = available - ? WHERE id = ?", quantity, id);
        jdbc.update("INSERT INTO inventory.inventory_reservations (variant_id, order_id, quantity) VALUES (?, ?, ?)", id, orderId, quantity);
    }

    @Transactional
    public void release(String id, String orderId, int quantity) {
        if (find(id, true).isEmpty()) return;
        int removed = jdbc.update("DELETE FROM inventory.inventory_reservations WHERE variant_id = ? AND order_id = ? AND quantity = ?",
                id, orderId, quantity);
        if (removed == 1) {
            movementContext(orderId,"RELEASE","RELEASE:"+orderId+":"+id,"SYSTEM","order-worker","Release cancelled order");
            jdbc.query("SELECT inventory.close_warehouse_stock(?,?,?,true)",rs->null,id,orderId,quantity);
            jdbc.update("UPDATE inventory.inventory_variants SET available = available + ? WHERE id = ?", quantity, id);
        }
    }

    @Transactional
    public void finalizeReservation(String id, String orderId, int quantity) {
        InventoryVariant stock = find(id, true)
                .orElseThrow(() -> new NotFoundException("Không tìm thấy tồn kho của biến thể sản phẩm"));
        Integer held = stock.reservations().get(orderId);
        if (held != null && held != quantity) throw new ConflictException("Số lượng hàng đã giữ không khớp với đơn hàng");
        int removed=jdbc.update("DELETE FROM inventory.inventory_reservations WHERE variant_id = ? AND order_id = ? AND quantity = ?", id, orderId, quantity);
        if(removed==1) {
            movementContext(orderId,"FINALIZE","FINALIZE:"+orderId+":"+id,"SYSTEM","order-worker","Finalize delivered order");
            jdbc.query("SELECT inventory.close_warehouse_stock(?,?,?,false)",rs->null,id,orderId,quantity);
            jdbc.update("""
                INSERT INTO inventory.stock_movements(variant_id,order_id,operation_key,kind,quantity,delta_available,available_after,actor_type,actor_id,reason)
                VALUES(?,?,?,'FINALIZE',?,0,?,'SYSTEM','order-worker','Finalize delivered order')
                """,id,orderId,"FINALIZE:"+orderId+":"+id,quantity,stock.available());
        }
    }
}
