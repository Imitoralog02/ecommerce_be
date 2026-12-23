package com.neora.customer.media;

import com.neora.shared.error.NotFoundException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Repository
public class MediaImageRepository {
    private static final String FIELDS = "id, purpose, content_type, size_bytes, width, height, created_at";
    private static final RowMapper<MediaImageInfo> INFO = (rs, row) -> new MediaImageInfo(
            rs.getString("id"), MediaPurpose.valueOf(rs.getString("purpose")), rs.getString("content_type"),
            rs.getInt("size_bytes"), rs.getInt("width"), rs.getInt("height"), rs.getTimestamp("created_at").toInstant());
    private final JdbcTemplate jdbc;
    private final int maxImages;
    private final long maxTotalBytes;

    public MediaImageRepository(JdbcTemplate jdbc, @Value("${app.media.max-images:50}") int maxImages,
                                @Value("${app.media.max-total-bytes:52428800}") long maxTotalBytes) {
        this.jdbc = jdbc; this.maxImages = maxImages; this.maxTotalBytes = maxTotalBytes;
    }

    public List<MediaImageInfo> list(String userId) {
        return jdbc.query("SELECT " + FIELDS + " FROM media.images WHERE user_id=? ORDER BY created_at DESC,id", INFO, userId);
    }

    @Transactional
    public MediaImageInfo create(String userId, MediaPurpose purpose, ImageNormalizer.Image image) {
        // Serialize quota checks with uploads for the same customer, across instances.
        jdbc.update("INSERT INTO customer.customer_users(user_id) VALUES (?) ON CONFLICT DO NOTHING", userId);
        jdbc.queryForObject("SELECT user_id FROM customer.customer_users WHERE user_id=? FOR UPDATE", String.class, userId);
        var usage = jdbc.queryForMap("SELECT count(*) AS images,coalesce(sum(size_bytes),0) AS bytes FROM media.images WHERE user_id=?", userId);
        if (((Number) usage.get("images")).longValue() >= maxImages ||
                ((Number) usage.get("bytes")).longValue() + image.bytes().length > maxTotalBytes)
            throw new MediaException(HttpStatus.CONFLICT, "Kho ảnh đã đầy. Hãy xóa ảnh không cần dùng rồi thử lại");
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO media.images(id,user_id,purpose,content_type,size_bytes,width,height,payload) VALUES (?,?,?,'image/jpeg',?,?,?,?)",
                id, userId, purpose.name(), image.bytes().length, image.width(), image.height(), image.bytes());
        return jdbc.queryForObject("SELECT " + FIELDS + " FROM media.images WHERE id=? AND user_id=?", INFO, id, userId);
    }

    public byte[] read(String userId, UUID id) {
        return jdbc.query("SELECT payload FROM media.images WHERE id=? AND user_id=?", (rs,row) -> rs.getBytes(1), id, userId)
                .stream().findFirst().orElseThrow(() -> new NotFoundException("Không tìm thấy ảnh"));
    }

    public void delete(String userId, UUID id) {
        if (jdbc.update("DELETE FROM media.images WHERE id=? AND user_id=?", id, userId) == 0)
            throw new NotFoundException("Không tìm thấy ảnh");
    }
}
