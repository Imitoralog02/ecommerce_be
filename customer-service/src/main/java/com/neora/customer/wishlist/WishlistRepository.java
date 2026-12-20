package com.neora.customer.wishlist;

import com.neora.customer.address.ShippingAddressRepository;
import com.neora.shared.error.ConflictException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.util.Optional;

@Repository
public class WishlistRepository {
    private final JdbcTemplate jdbc;
    private final ShippingAddressRepository customers;

    public WishlistRepository(JdbcTemplate jdbc, ShippingAddressRepository customers) {
        this.jdbc = jdbc;
        this.customers = customers;
    }

    public Optional<Wishlist> findById(String userId) {
        return Optional.of(new Wishlist(userId, jdbc.query(
                "SELECT product_id, added_at FROM wishlist.wishlist_items WHERE user_id = ? ORDER BY added_at DESC, product_id",
                (rs, row) -> new WishlistItem(rs.getString("product_id"), rs.getTimestamp("added_at").toInstant()), userId)));
    }

    @Transactional
    public Wishlist add(String userId, WishlistItem item, int maxItems) {
        customers.lockUser(userId);
        Wishlist current = findById(userId).orElseThrow();
        if (current.items().stream().anyMatch(existing -> existing.productId().equals(item.productId()))) return current;
        if (current.items().size() >= maxItems) throw new ConflictException("Danh sách yêu thích đã đạt giới hạn 100 sản phẩm");
        jdbc.update("INSERT INTO wishlist.wishlist_items (user_id, product_id, added_at) VALUES (?, ?, ?)",
                userId, item.productId(), Timestamp.from(item.addedAt()));
        return findById(userId).orElseThrow();
    }

    @Transactional
    public Wishlist remove(String userId, String productId) {
        customers.lockUser(userId);
        jdbc.update("DELETE FROM wishlist.wishlist_items WHERE user_id = ? AND product_id = ?", userId, productId);
        return findById(userId).orElseThrow();
    }

    @Transactional
    public void deleteById(String userId) {
        customers.lockUser(userId);
        jdbc.update("DELETE FROM wishlist.wishlist_items WHERE user_id = ?", userId);
    }
}
