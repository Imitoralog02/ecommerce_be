package com.neora.customer.address;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class ShippingAddressRepository {
    private final JdbcTemplate jdbc;
    private static final RowMapper<ShippingAddress> ADDRESS = (rs, row) -> new ShippingAddress(
            rs.getString("id"), rs.getString("user_id"), rs.getString("recipient_name"),
            rs.getString("phone_number"), rs.getString("street_address"), rs.getString("ward"),
            rs.getString("district"), rs.getString("city"), rs.getBoolean("is_default"),
            rs.getString("label"), rs.getTimestamp("created_at").toInstant(), rs.getTimestamp("updated_at").toInstant());

    public ShippingAddressRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public void lockUser(String userId) {
        jdbc.update("INSERT INTO customer.customer_users (user_id) VALUES (?) ON CONFLICT DO NOTHING", userId);
        jdbc.queryForObject("SELECT user_id FROM customer.customer_users WHERE user_id = ? FOR UPDATE", String.class, userId);
    }

    public List<ShippingAddress> findByUserIdOrderByCreatedAtDesc(String userId) {
        return jdbc.query("SELECT * FROM address.shipping_addresses WHERE user_id = ? ORDER BY created_at DESC, id", ADDRESS, userId);
    }

    public Optional<ShippingAddress> findByIdAndUserId(String id, String userId) {
        return jdbc.query("SELECT * FROM address.shipping_addresses WHERE id = ? AND user_id = ?", ADDRESS, id, userId)
                .stream().findFirst();
    }

    public long countByUserId(String userId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM address.shipping_addresses WHERE user_id = ?", Long.class, userId);
    }

    public ShippingAddress insert(ShippingAddress address) {
        String id = address.id() == null ? UUID.randomUUID().toString() : address.id();
        jdbc.update("""
                INSERT INTO address.shipping_addresses (id, user_id, recipient_name, phone_number, street_address,
                    ward, district, city, is_default, label, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, address.userId(), address.recipientName(), address.phoneNumber(), address.streetAddress(),
                address.ward(), address.district(), address.city(), address.isDefault(), address.label(),
                Timestamp.from(address.createdAt()), Timestamp.from(address.updatedAt()));
        return findByIdAndUserId(id, address.userId()).orElseThrow();
    }

    public ShippingAddress save(ShippingAddress address) {
        jdbc.update("""
                UPDATE address.shipping_addresses SET recipient_name = ?, phone_number = ?, street_address = ?,
                    ward = ?, district = ?, city = ?, is_default = ?, label = ?, updated_at = ?
                WHERE id = ? AND user_id = ?
                """, address.recipientName(), address.phoneNumber(), address.streetAddress(), address.ward(),
                address.district(), address.city(), address.isDefault(), address.label(), Timestamp.from(address.updatedAt()),
                address.id(), address.userId());
        return findByIdAndUserId(address.id(), address.userId()).orElseThrow();
    }

    public void clearDefault(String userId) {
        jdbc.update("UPDATE address.shipping_addresses SET is_default = FALSE, updated_at = CURRENT_TIMESTAMP WHERE user_id = ? AND is_default", userId);
    }

    public void deleteByIdAndUserId(String id, String userId) {
        jdbc.update("DELETE FROM address.shipping_addresses WHERE id = ? AND user_id = ?", id, userId);
    }
}
