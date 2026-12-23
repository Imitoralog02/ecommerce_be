package com.neora.order.promotion;

import com.neora.shared.error.ConflictException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Repository
public class PromotionRepository {
    private final JdbcTemplate jdbc;

    public PromotionRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    private static Timestamp timestamp(Instant value) { return value == null ? null : Timestamp.from(value); }
    private static Instant instant(ResultSet rs, String name) throws SQLException {
        Timestamp value = rs.getTimestamp(name);
        return value == null ? null : value.toInstant();
    }

    private Promotion map(ResultSet rs, int row) throws SQLException {
        String code = rs.getString("code");
        Map<String, Promotion.Claim> claims = new LinkedHashMap<>();
        Map<String, Integer> used = new LinkedHashMap<>();
        jdbc.query("SELECT order_id, user_id, claimed_at FROM promotion.promotion_claims WHERE code = ?",
                (claim, index) -> {
                    String userId = claim.getString("user_id");
                    claims.put(claim.getString("order_id"), new Promotion.Claim(userId, instant(claim, "claimed_at")));
                    used.merge(userId, 1, Integer::sum);
                    return null;
                }, code);
        return new Promotion(code, rs.getString("title"), Promotion.DiscountType.valueOf(rs.getString("type")),
                rs.getBigDecimal("value"), rs.getBigDecimal("min_subtotal"), rs.getBigDecimal("max_discount"),
                instant(rs, "starts_at"), instant(rs, "ends_at"), rs.getBoolean("active"),
                rs.getObject("max_total_uses", Integer.class), rs.getObject("max_uses_per_user", Integer.class),
                rs.getInt("total_uses"), used, claims);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Optional<Promotion> findById(String code) {
        return jdbc.query("SELECT * FROM promotion.promotions WHERE code = ?", this::map, code).stream().findFirst();
    }

    public Optional<Promotion> lock(String code) {
        return jdbc.query("SELECT * FROM promotion.promotions WHERE code = ? FOR UPDATE", this::map, code).stream().findFirst();
    }

    public boolean existsById(String code) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM promotion.promotions WHERE code = ?)", Boolean.class, code));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<Promotion> findAll() { return jdbc.query("SELECT * FROM promotion.promotions WHERE archived_at IS NULL ORDER BY code", this::map); }

    @Transactional
    public Promotion insert(Promotion promotion) {
        jdbc.update("""
                INSERT INTO promotion.promotions (code, title, type, value, min_subtotal, max_discount, starts_at, ends_at,
                    active, max_total_uses, max_uses_per_user, total_uses) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, promotion.code(), promotion.title(), promotion.type().name(), promotion.value(), promotion.minSubtotal(),
                promotion.maxDiscount(), timestamp(promotion.startsAt()), timestamp(promotion.endsAt()), promotion.active(),
                promotion.maxTotalUses(), promotion.maxUsesPerUser(), promotion.totalUses());
        if (promotion.claims() != null) promotion.claims().forEach((orderId, claim) ->
                insertClaim(promotion.code(), orderId, claim.userId(), claim.claimedAt()));
        return promotion;
    }

    @Transactional
    public boolean claim(String code, String userId, String orderId, Instant now) {
        Promotion promotion = lock(code).orElseThrow(() -> new IllegalArgumentException("Mã ưu đãi không tồn tại"));
        Promotion.Claim existing = promotion.claims().get(orderId);
        if (existing != null && existing.userId().equals(userId)) return false;
        if (existing != null || !promotion.active()
                || promotion.startsAt() != null && now.isBefore(promotion.startsAt())
                || promotion.endsAt() != null && !now.isBefore(promotion.endsAt())
                || promotion.maxTotalUses() != null && promotion.totalUses() >= promotion.maxTotalUses()
                || promotion.maxUsesPerUser() != null && promotion.usedByUser().getOrDefault(userId, 0) >= promotion.maxUsesPerUser()) {
            throw new ConflictException("Mã ưu đãi đã hết lượt hoặc không còn hiệu lực");
        }
        insertClaim(code, orderId, userId, now);
        jdbc.update("UPDATE promotion.promotions SET total_uses = total_uses + 1 WHERE code = ?", code);
        return true;
    }

    @Transactional
    public void release(String code, String userId, String orderId) {
        if (lock(code).isEmpty()) return;
        if (jdbc.update("DELETE FROM promotion.promotion_claims WHERE code = ? AND order_id = ? AND user_id = ?", code, orderId, userId) == 1) {
            jdbc.update("UPDATE promotion.promotions SET total_uses = GREATEST(0, total_uses - 1) WHERE code = ?", code);
        }
    }


    private void insertClaim(String code, String orderId, String userId, Instant now) {
        jdbc.update("INSERT INTO promotion.promotion_claims (code, order_id, user_id, claimed_at) VALUES (?, ?, ?, ?)",
                code, orderId, userId, timestamp(now));
    }
}
