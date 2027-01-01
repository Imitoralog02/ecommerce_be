package com.neora.inventory.flashsale;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class FlashSaleRepository {
    private final JdbcTemplate jdbc;

    public FlashSaleRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    private FlashSale map(ResultSet rs, int row) throws SQLException {
        String id = rs.getString("id");
        List<FlashSale.Offer> offers = jdbc.query("""
                SELECT product_id, sale_price, quota FROM catalog_ref.flash_sale_offers
                WHERE campaign_id = ? ORDER BY position
                """, (offer, index) -> new FlashSale.Offer(offer.getString("product_id"),
                offer.getBigDecimal("sale_price"), offer.getObject("quota", Integer.class)), id);
        return new FlashSale(id, rs.getString("title"), rs.getTimestamp("starts_at").toInstant(),
                rs.getTimestamp("ends_at").toInstant(), rs.getBoolean("active"), offers);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Optional<FlashSale> findById(String id) {
        return jdbc.query("SELECT * FROM catalog_ref.flash_sales WHERE id = ?", this::map, id).stream().findFirst();
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<FlashSale> findAll() {
        return jdbc.query("SELECT * FROM catalog_ref.flash_sales WHERE archived_at IS NULL ORDER BY starts_at DESC, id", this::map);
    }

    public boolean existsById(String id) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM catalog_ref.flash_sales WHERE id = ?)", Boolean.class, id));
    }

    @Transactional
    public FlashSale insert(FlashSale campaign) {
        String id = campaign.id() == null ? UUID.randomUUID().toString() : campaign.id();
        jdbc.update("INSERT INTO catalog_ref.flash_sales (id, title, starts_at, ends_at, active) VALUES (?, ?, ?, ?, ?)",
                id, campaign.title(), Timestamp.from(campaign.startsAt()), Timestamp.from(campaign.endsAt()), campaign.active());
        int position = 0;
        for (FlashSale.Offer offer : campaign.offers()) {
            jdbc.update("INSERT INTO catalog_ref.flash_sale_offers (campaign_id, product_id, position, sale_price, quota) VALUES (?, ?, ?, ?, ?)",
                    id, offer.productId(), position++, offer.salePrice(), offer.quota());
        }
        return new FlashSale(id, campaign.title(), campaign.startsAt(), campaign.endsAt(), campaign.active(), campaign.offers());
    }
}
