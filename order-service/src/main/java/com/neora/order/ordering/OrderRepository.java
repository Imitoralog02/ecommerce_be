package com.neora.order.ordering;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.ArrayList;
import com.neora.shared.admin.AdminSearch;
import java.util.Optional;

@Repository
public class OrderRepository {
    private final JdbcTemplate jdbc;

    public OrderRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    private static Timestamp timestamp(Instant value) { return value == null ? null : Timestamp.from(value); }
    private static Instant instant(ResultSet rs, String name) throws SQLException {
        Timestamp value = rs.getTimestamp(name);
        return value == null ? null : value.toInstant();
    }

    private final RowMapper<OrderItem> itemMapper = (rs, row) -> new OrderItem(rs.getString("cart_item_id"),
            rs.getString("product_id"), rs.getString("title"), rs.getString("image_path"),
            rs.getString("selected_size"), rs.getString("selected_color"), rs.getInt("quantity"),
            rs.getBigDecimal("unit_price"), rs.getBigDecimal("subtotal"), rs.getString("flash_sale_id"),rs.getLong("cart_item_revision"));

    private Order map(ResultSet rs, int row) throws SQLException {
        String id = rs.getString("id");
        List<OrderItem> items = jdbc.query("SELECT * FROM ordering.order_items WHERE order_id = ? ORDER BY position", itemMapper, id);
        String state = rs.getString("inventory_state");
        return new Order(
            id,
            rs.getString("user_id"),
            OrderStatus.valueOf(rs.getString("status")),
            state == null ? null : InventoryState.valueOf(state),
            items,
            rs.getBigDecimal("subtotal"),
            rs.getBigDecimal("shipping_fee"),
            rs.getBigDecimal("discount"),
            rs.getBigDecimal("total"),
            rs.getString("shipping_type"),
            rs.getString("payment_type"),
            rs.getString("recipient_name"),
            rs.getString("phone"),
            rs.getString("address_line"),
            rs.getString("request_fingerprint"),
            instant(rs, "inventory_claimed_until"),
            instant(rs, "cart_cleared_at"),
            rs.getString("tracking_number"),
            rs.getString("estimated_delivery"),
            instant(rs, "created_at"),
            instant(rs, "updated_at"),
            rs.getString("coupon_code"),
            rs.getString("inventory_claim_id")
        );
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Optional<Order> findById(String id) {
        return jdbc.query("SELECT * FROM ordering.orders WHERE id = ?", this::map, id).stream().findFirst();
    }

    public Optional<Order> lock(String id) {
        return jdbc.query("SELECT * FROM ordering.orders WHERE id=? FOR UPDATE",this::map,id).stream().findFirst();
    }

    public void actor(String type,String id,String reason) {
        jdbc.query("SELECT set_config('app.order_actor_type',?,true),set_config('app.order_actor',?,true),set_config('app.order_reason',?,true)",
                rs -> null,type,id==null ? "":id,reason);
    }
    public void lockRequest(String id) {
        jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended(?,0))",rs -> null,"checkout:"+id);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Optional<Order> findByIdAndUserId(String id, String userId) {
        return jdbc.query("SELECT * FROM ordering.orders WHERE id = ? AND user_id = ?", this::map, id, userId).stream().findFirst();
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<Order> findByUserIdOrderByCreatedAtDesc(String userId) {
        return jdbc.query("SELECT * FROM ordering.orders WHERE user_id = ? ORDER BY created_at DESC, id", this::map, userId);
    }

    public long countVisible() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM ordering.orders WHERE status <> 'ABANDONED'", Long.class);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<Order> findVisiblePage(int page, int size) {
        return jdbc.query("SELECT * FROM ordering.orders WHERE status <> 'ABANDONED' ORDER BY created_at DESC, id LIMIT ? OFFSET ?",
                this::map, size, (long) page * size);
    }

    public record VisibleSummary(long total, long needsAction, long shipped, long delivered, java.util.Map<String,Long> statusCounts) {}
    public record VisibleSearch(List<Order> content, VisibleSummary summary) {}

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public VisibleSearch searchVisible(int page,int size,String keyword,OrderStatus status) {
        return searchVisible(page,size,keyword,status,null,null,null,null);
    }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public VisibleSearch searchVisible(int page,int size,String keyword,OrderStatus status,String customerId,
            String paymentType,java.time.LocalDate from,java.time.LocalDate to) {
        return searchVisible(page,size,keyword,status,customerId,paymentType,from,to,com.neora.shared.admin.ReportDataScope.BUSINESS);
    }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public VisibleSearch searchVisible(int page,int size,String keyword,OrderStatus status,String customerId,
            String paymentType,java.time.LocalDate from,java.time.LocalDate to,com.neora.shared.admin.ReportDataScope dataScope) {
        int safePage=Math.max(0,page),safeSize=Math.clamp(size,1,100);
        if(from!=null&&to!=null&&to.isBefore(from))throw new IllegalArgumentException("Ngày kết thúc phải sau ngày bắt đầu.");
        String where=" WHERE status <> 'ABANDONED' AND "+dataScope.predicate("ordering.orders.user_id");
        var args=new ArrayList<Object>();
        String pattern=AdminSearch.pattern(keyword);
        if(keyword!=null&&!keyword.isBlank()){where+=" AND "+AdminSearch.contains("concat_ws(' ',id,recipient_name,phone,tracking_number)");args.add(pattern);}
        if(customerId!=null&&!customerId.isBlank()){if(customerId.length()>100)throw new IllegalArgumentException("Mã khách hàng quá dài.");where+=" AND user_id=?";args.add(customerId);}
        if(paymentType!=null&&!paymentType.isBlank()){
            if(paymentType.equals("COD"))where+=" AND payment_type IN ('COD','CASH_ON_DELIVERY')";
            else {where+=" AND payment_type=?";args.add(paymentType);}
        }
        if(from!=null){where+=" AND created_at>=?";args.add(Timestamp.from(from.atStartOfDay(java.time.ZoneOffset.UTC).toInstant()));}
        if(to!=null){where+=" AND created_at<?";args.add(Timestamp.from(to.plusDays(1).atStartOfDay(java.time.ZoneOffset.UTC).toInstant()));}
        var counts=new java.util.LinkedHashMap<String,Long>();
        jdbc.query("SELECT status,count(*) AS count FROM ordering.orders"+where+" GROUP BY status ORDER BY status",(rs,row)->{
            counts.put(rs.getString("status"),rs.getLong("count"));return 0;
        },args.toArray());
        var selected=new java.util.LinkedHashMap<>(counts);
        if(status!=null){selected.entrySet().removeIf(entry->!entry.getKey().equals(status.name()));where+=" AND status=?";args.add(status.name());}
        long total=selected.values().stream().mapToLong(Long::longValue).sum();
        long needsAction=java.util.List.of("PENDING","CONFIRMED","PROCESSING").stream().mapToLong(value->selected.getOrDefault(value,0L)).sum();
        var summary=new VisibleSummary(total,needsAction,selected.getOrDefault("SHIPPED",0L),selected.getOrDefault("DELIVERED",0L),counts);
        args.add(safeSize);args.add((long)safePage*safeSize);
        return new VisibleSearch(jdbc.query("SELECT * FROM ordering.orders"+where+" ORDER BY created_at DESC,id LIMIT ? OFFSET ?",this::map,args.toArray()),summary);
    }

    @Transactional
    public Order insert(Order order) { return insert(order,null); }

    @Transactional
    public Order insert(Order order,String administrator) {
        if(administrator==null) actor("CUSTOMER",order.userId(),order.status()==OrderStatus.ABANDONED ? "REQUEST_ABANDONED":"ORDER_SUBMITTED");
        else actor("ADMIN",administrator,"MANUAL_ORDER");
        jdbc.update("""
                INSERT INTO ordering.orders (id, user_id, status, inventory_state, subtotal, shipping_fee, discount, total,
                    shipping_type, payment_type, recipient_name, phone, address_line, request_fingerprint,
                    inventory_claimed_until, cart_cleared_at, tracking_number, estimated_delivery, created_at, updated_at,
                    coupon_code, inventory_claim_id)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?::date, ?, ?, ?, ?)
                """, order.id(), order.userId(), order.status().name(),
                order.inventoryState() == null ? null : order.inventoryState().name(), order.subtotal(),
                order.shippingFee(), order.discount(), order.total(), order.shippingType(), order.paymentType(),
                order.recipientName(), order.phone(), order.addressLine(), order.requestFingerprint(),
                timestamp(order.inventoryClaimedUntil()), timestamp(order.cartClearedAt()),
                order.trackingNumber(), order.estimatedDelivery(), timestamp(order.createdAt()), timestamp(order.updatedAt()),
                order.couponCode(), order.inventoryClaimId());
        if(com.neora.order.ordering.OrderPricing.online(order.paymentType())) jdbc.update("UPDATE ordering.orders SET payment_expires_at=created_at+interval '15 minutes' WHERE id=?",order.id());
        int position = 0;
        for (OrderItem item : order.items()) {
            jdbc.update("""
                    INSERT INTO ordering.order_items (order_id, position, cart_item_id, product_id, title, image_path,
                        selected_size, selected_color, quantity, unit_price, subtotal, flash_sale_id,cart_item_revision)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, order.id(), position++, item.cartItemId(), item.productId(), item.title(), item.imagePath(),
                    item.selectedSize(), item.selectedColor(), item.quantity(), item.unitPrice(), item.subtotal(), item.flashSaleId(),item.cartItemRevision());
        }
        return order;
    }



    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<Order> findTop100ByInventoryStateOrderByCreatedAtAsc(InventoryState state) {
        return jdbc.query("SELECT * FROM ordering.orders WHERE inventory_state = ? ORDER BY created_at LIMIT 100", this::map, state.name());
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<Order> findTop100ByInventoryStateAndCartClearedAtIsNullOrderByCreatedAtAsc(InventoryState state) {
        return jdbc.query("SELECT * FROM ordering.orders WHERE inventory_state = ? AND cart_cleared_at IS NULL ORDER BY created_at LIMIT 100", this::map, state.name());
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<Order> findTop100ByStatusAndInventoryStateOrderByCreatedAtAsc(OrderStatus status, InventoryState state) {
        return jdbc.query("SELECT * FROM ordering.orders WHERE status = ? AND inventory_state = ? ORDER BY created_at LIMIT 100", this::map, status.name(), state.name());
    }




    @Transactional(readOnly=true)
    public List<Order> findRejectedNeedingRelease() {
        return jdbc.query("SELECT * FROM ordering.orders WHERE status='CANCELLED' AND inventory_state='REJECTED' AND rejection_reconciled_at IS NULL ORDER BY created_at LIMIT 100",this::map);
    }
    public void markRejectionReconciled(String id) {
        jdbc.update("UPDATE ordering.orders SET rejection_reconciled_at=CURRENT_TIMESTAMP WHERE id=? AND inventory_state='REJECTED'",id);
    }

    public boolean claimInventory(String id, String claimId, Instant now) {
        return jdbc.update("""
                UPDATE ordering.orders SET inventory_claimed_until = ?, inventory_claim_id = ?
                WHERE id = ? AND inventory_state = 'PENDING'
                    AND (inventory_claimed_until IS NULL OR inventory_claimed_until < ?)
                """, timestamp(now.plusSeconds(30)), claimId, id, timestamp(now)) == 1;
    }

    @Transactional
    public boolean confirmInventory(String id, String claimId, Instant now) {
        actor("SYSTEM","order-worker","INVENTORY_RESERVED");
        return jdbc.update("""
                UPDATE ordering.orders SET inventory_state = 'RESERVED', status = CASE WHEN payment_type IN ('SEPAY','SEPAY_SANDBOX') THEN 'PENDING' ELSE 'CONFIRMED' END, updated_at = ?,
                    inventory_claimed_until = NULL, inventory_claim_id = NULL
                WHERE id = ? AND inventory_state = 'PENDING' AND inventory_claim_id = ?
                """, timestamp(now), id, claimId) == 1;
    }

    @Transactional
    public void rejectInventory(String id, String claimId, Instant now) {
        actor("SYSTEM","order-worker","INVENTORY_REJECTED");
        jdbc.update("""
                UPDATE ordering.orders SET inventory_state = 'REJECTED', status = 'CANCELLED', updated_at = ?,
                    inventory_claimed_until = NULL, inventory_claim_id = NULL
                WHERE id = ? AND inventory_state = 'PENDING' AND inventory_claim_id = ?
                """, timestamp(now), id, claimId);
    }

    public java.time.Instant paymentDeadline(String id) {
        return jdbc.queryForObject("SELECT payment_expires_at FROM ordering.orders WHERE id=?",(rs,row)->rs.getTimestamp(1)==null?null:rs.getTimestamp(1).toInstant(),id);
    }

    public void retryInventory(String id, String claimId) {
        jdbc.update("UPDATE ordering.orders SET inventory_claimed_until = NULL, inventory_claim_id = NULL WHERE id = ? AND inventory_state = 'PENDING' AND inventory_claim_id = ?", id, claimId);
    }

    public void markCartCleared(String id, Instant now) {
        jdbc.update("UPDATE ordering.orders SET cart_cleared_at = ? WHERE id = ? AND inventory_state IN ('RESERVED','FINALIZED') AND cart_cleared_at IS NULL", timestamp(now), id);
    }

    public void markInventoryReleased(String id, Instant now) {
        jdbc.update("UPDATE ordering.orders SET inventory_state = 'RELEASED', updated_at = ?, inventory_claimed_until = NULL WHERE id = ? AND inventory_state = 'RELEASE_PENDING'", timestamp(now), id);
    }

    public void retryRelease(String id) {
        jdbc.update("UPDATE ordering.orders SET inventory_state = 'RELEASE_PENDING' WHERE id = ? AND status = 'CANCELLED' AND inventory_state = 'RELEASED'", id);
    }

    public void markInventoryFinalized(String id, Instant now) {
        jdbc.update("UPDATE ordering.orders SET inventory_state = 'FINALIZED', updated_at = ? WHERE id = ? AND status = 'DELIVERED' AND inventory_state = 'RESERVED'", timestamp(now), id);
    }

    @Transactional
    public Optional<Order> cancel(String id, String userId, Instant now) {
        actor("CUSTOMER",userId,"CUSTOMER_CANCELLED");
        int changed = jdbc.update("""
                UPDATE ordering.orders SET status = 'CANCELLED', inventory_state = 'RELEASE_PENDING', updated_at = ?
                WHERE id = ? AND user_id = ? AND status IN ('PENDING','CONFIRMED') AND inventory_state IN ('PENDING','RESERVED')
                """, timestamp(now), id, userId);
        return changed == 1 ? findById(id) : Optional.empty();
    }

    @Transactional
    public Optional<Order> advance(String id, OrderStatus previous, OrderStatus next,
                                   String trackingNumber, String estimatedDelivery, Instant now) {
        int changed = jdbc.update("""
                UPDATE ordering.orders SET status = ?, updated_at = ?, tracking_number = COALESCE(?, tracking_number),
                    estimated_delivery = COALESCE(?::date, estimated_delivery)
                WHERE id = ? AND status = ? AND inventory_state = 'RESERVED'
                """, next.name(), timestamp(now), trackingNumber, estimatedDelivery, id, previous.name());
        if (changed == 0) return Optional.empty();
        return findById(id);
    }




}
