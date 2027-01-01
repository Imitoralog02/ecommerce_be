package com.neora.inventory.flashsale;

import com.neora.shared.error.ConflictException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Optional;

@Repository
public class FlashSaleAllocationRepository {
    private final JdbcTemplate jdbc;

    public FlashSaleAllocationRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public Optional<FlashSaleAllocation> findById(String id) { return find(id, false); }

    private Optional<FlashSaleAllocation> find(String id, boolean lock) {
        return jdbc.query("SELECT * FROM flash_sale.flash_sale_allocations WHERE id = ?" + (lock ? " FOR UPDATE" : ""),
                (rs, row) -> new FlashSaleAllocation(rs.getString("id"), rs.getString("campaign_id"),
                        rs.getString("product_id"), rs.getInt("capacity"), rs.getInt("available"),
                        new LinkedHashMap<>()), id).stream().findFirst().map(allocation -> {
            jdbc.query("SELECT order_id, quantity FROM flash_sale.flash_sale_reservations WHERE allocation_id = ?",
                    (rs, row) -> allocation.reservations().put(rs.getString("order_id"), rs.getInt("quantity")), id);
            return allocation;
        });
    }

    public FlashSaleAllocation createIfAbsent(String id, String campaignId, String productId, int quota) {
        jdbc.update("""
                INSERT INTO flash_sale.flash_sale_allocations (id, campaign_id, product_id, capacity, available)
                VALUES (?, ?, ?, ?, ?) ON CONFLICT DO NOTHING
                """, id, campaignId, productId, quota, quota);
        return findById(id).orElseThrow();
    }

    @Transactional
    public void reserve(String id, String orderId, int quantity) {
        FlashSaleAllocation stock = find(id, true).orElseThrow();
        Integer held = stock.reservations().get(orderId);
        if (held != null) {
            if (held == quantity) return;
            throw new ConflictException("Đơn hàng đã giữ hạn mức Flash Sale với số lượng khác");
        }
        if (stock.available() < quantity) throw new ConflictException("Sản phẩm đã hết lượt Flash Sale");
        jdbc.update("UPDATE flash_sale.flash_sale_allocations SET available = available - ? WHERE id = ?", quantity, id);
        jdbc.update("INSERT INTO flash_sale.flash_sale_reservations (allocation_id, order_id, quantity) VALUES (?, ?, ?)", id, orderId, quantity);
    }

    @Transactional
    public void release(String id, String orderId, int quantity) {
        if (find(id, true).isEmpty()) return;
        int removed = jdbc.update("DELETE FROM flash_sale.flash_sale_reservations WHERE allocation_id = ? AND order_id = ? AND quantity = ?",
                id, orderId, quantity);
        if (removed == 1) jdbc.update("UPDATE flash_sale.flash_sale_allocations SET available = available + ? WHERE id = ?", quantity, id);
    }

    @Transactional
    public void finalizeReservation(String id, String orderId, int quantity) {
        FlashSaleAllocation stock = find(id, true).orElse(null);
        if (stock == null) return;
        Integer held = stock.reservations().get(orderId);
        if (held != null && held != quantity) throw new ConflictException("Số lượng Flash Sale đã giữ không khớp đơn hàng");
        jdbc.update("DELETE FROM flash_sale.flash_sale_reservations WHERE allocation_id = ? AND order_id = ? AND quantity = ?",
                id, orderId, quantity);
    }
}
