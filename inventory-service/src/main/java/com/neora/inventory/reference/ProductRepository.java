package com.neora.inventory.reference;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class ProductRepository {
    private final JdbcTemplate jdbc;
    private static final RowMapper<Product> PRODUCT = (rs, row) -> new Product(
            rs.getString("id"), rs.getString("piece_number"), rs.getString("title"), rs.getString("brand"),
            rs.getString("sub_category"), rs.getString("category"), rs.getBigDecimal("price"),
            rs.getBigDecimal("original_price"), rs.getString("composition"), rs.getString("description"),
            strings(rs, "available_sizes"), strings(rs, "available_colors"), strings(rs, "color_names"),
            rs.getString("image_type"), rs.getString("image_path"), rs.getString("tag"), rs.getBoolean("hero_piece"),
            rs.getDouble("rating"), rs.getInt("review_count"), rs.getInt("sold_count"), rs.getBoolean("active"),
            rs.getTimestamp("created_at").toInstant(), rs.getTimestamp("updated_at").toInstant());

    public ProductRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    private static List<String> strings(ResultSet rs, String column) throws SQLException {
        var array = rs.getArray(column);
        try { return List.copyOf(Arrays.asList((String[]) array.getArray())); }
        finally { array.free(); }
    }

    public long count() { return jdbc.queryForObject("SELECT count(*) FROM catalog_ref.products", Long.class); }

    public Optional<Product> findById(String id) {
        return jdbc.query("SELECT * FROM catalog_ref.product_details WHERE id = ? AND id IN (SELECT id FROM catalog_ref.products WHERE deleted_at IS NULL)", PRODUCT, id).stream().findFirst();
    }

    public List<java.util.Map<String,Object>> categoryDefinitions() { return jdbc.queryForList("SELECT name,visible,position FROM storefront.categories ORDER BY position,name,id"); }

    public List<Product> findAll() {
        return jdbc.query("SELECT * FROM catalog_ref.product_details WHERE id IN (SELECT id FROM catalog_ref.products WHERE deleted_at IS NULL) ORDER BY created_at DESC, id", PRODUCT);
    }

    public List<Product> findByActiveTrueOrderByCreatedAtDesc() {
        return jdbc.query("SELECT * FROM catalog_ref.product_details WHERE active ORDER BY created_at DESC, id", PRODUCT);
    }

    public long countSearch(String keyword, String category) {
        var filter = filter(keyword, category);
        return jdbc.queryForObject("SELECT count(*) FROM catalog_ref.products" + filter.sql(), Long.class, filter.values().toArray());
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ProductPage searchPage(String keyword, String category, int page, int size) {
        // Keep count/content consistent without including Flash Sale's lazy quota writes.
        return new ProductPage(search(keyword, category, page, size), countSearch(keyword, category));
    }

    public List<Product> search(String keyword, String category, int page, int size) {
        var filter = filter(keyword, category);
        var values = new ArrayList<>(filter.values());
        values.add(size);
        values.add((long) page * size);
        return jdbc.query("SELECT * FROM catalog_ref.product_details" + filter.sql() + " ORDER BY created_at DESC, id LIMIT ? OFFSET ?",
                PRODUCT, values.toArray());
    }

    private Filter filter(String keyword, String category) {
        String sql = " WHERE active AND id IN (SELECT id FROM catalog_ref.products WHERE deleted_at IS NULL)";
        var values = new ArrayList<Object>();
        if (category != null && !category.isBlank()) {
            sql += " AND lower(category) = lower(?)";
            values.add(category);
        }
        if (keyword != null && !keyword.isBlank()) {
            sql += " AND (strpos(lower(title), lower(?)) > 0 OR strpos(lower(brand), lower(?)) > 0)";
            values.add(keyword.trim());
            values.add(keyword.trim());
        }
        return new Filter(sql, values);
    }

    @Transactional
    public Product save(Product product) {
        if (product.availableColors().size() != product.colorNames().size()) {
            throw new IllegalArgumentException("Each product color must have a matching display name");
        }
        String id = product.id() == null ? UUID.randomUUID().toString() : product.id();
        // The upsert locks the parent before replacing its ordered sizes/colors.
        jdbc.update("""
                INSERT INTO catalog_ref.products (id, piece_number, title, brand, sub_category, category, price, original_price,
                    composition, description, image_type, image_path, tag, hero_piece, rating, review_count,
                    sold_count, active, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (id) DO UPDATE SET piece_number=EXCLUDED.piece_number, title=EXCLUDED.title,
                    brand=EXCLUDED.brand, sub_category=EXCLUDED.sub_category, category=EXCLUDED.category,
                    price=EXCLUDED.price, original_price=EXCLUDED.original_price, composition=EXCLUDED.composition,
                    description=EXCLUDED.description, image_type=EXCLUDED.image_type, image_path=EXCLUDED.image_path,
                    tag=EXCLUDED.tag, hero_piece=EXCLUDED.hero_piece, rating=EXCLUDED.rating,
                    review_count=EXCLUDED.review_count, sold_count=EXCLUDED.sold_count, active=EXCLUDED.active,
                    updated_at=EXCLUDED.updated_at
                """, id, product.pieceNumber(), product.title(), product.brand(), product.subCategory(), product.category(),
                product.price(), product.originalPrice(), product.composition(), product.description(), product.imageType(),
                product.imagePath(), product.tag(), product.heroPiece(), product.rating(), product.reviewCount(),
                product.soldCount(), product.active(), Timestamp.from(product.createdAt()), Timestamp.from(product.updatedAt()));
        jdbc.update("DELETE FROM catalog_ref.product_sizes WHERE product_id = ?", id);
        for (int position = 0; position < product.availableSizes().size(); position++) {
            jdbc.update("INSERT INTO catalog_ref.product_sizes (product_id, position, size) VALUES (?, ?, ?)",
                    id, position, product.availableSizes().get(position));
        }
        jdbc.update("DELETE FROM catalog_ref.product_colors WHERE product_id = ?", id);
        for (int position = 0; position < product.colorNames().size(); position++) {
            jdbc.update("INSERT INTO catalog_ref.product_colors (product_id, position, color_code, color_name) VALUES (?, ?, ?, ?)",
                    id, position, product.availableColors().get(position), product.colorNames().get(position));
        }
        return findById(id).orElseThrow();
    }

    @Transactional
    public List<Product> saveAll(Iterable<Product> products) {
        var saved = new ArrayList<Product>();
        for (Product product : products) saved.add(save(product));
        return saved;
    }

    private record Filter(String sql, List<Object> values) {}
    public record ProductPage(List<Product> content, long totalElements) {}
}
