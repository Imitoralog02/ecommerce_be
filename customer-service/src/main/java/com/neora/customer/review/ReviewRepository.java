package com.neora.customer.review;

import com.neora.shared.error.ConflictException;
import com.neora.shared.error.NotFoundException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.*;

@Repository
public class ReviewRepository {
    private final JdbcTemplate jdbc;
    public ReviewRepository(JdbcTemplate jdbc) { this.jdbc=jdbc; }
    private void lockOwner(String user) {
        jdbc.update("INSERT INTO customer.customer_users(user_id) VALUES (?) ON CONFLICT DO NOTHING",user);
        jdbc.queryForObject("SELECT user_id FROM customer.customer_users WHERE user_id=? FOR UPDATE",String.class,user);
    }
    private RowMapper<ReviewResponse> mapper(String viewer) {
        return (rs,row) -> {
            UUID id=rs.getObject("id",UUID.class);
            var imageIds=jdbc.query("SELECT id FROM review.published_images WHERE review_id=? ORDER BY position",(r,n)->r.getString(1),id);
            return new ReviewResponse(id.toString(),"Khách hàng NÉORA",true,rs.getInt("rating"),rs.getString("comment"),
                    ReviewRequest.Fit.valueOf(rs.getString("fit")),rs.getString("selected_size"),rs.getString("selected_color"),
                    rs.getObject("height_cm",Integer.class),rs.getObject("weight_kg",Integer.class),rs.getTimestamp("created_at").toInstant(),
                    imageIds,rs.getInt("helpful_count"),rs.getBoolean("helpful_by_me"),Objects.equals(viewer,rs.getString("user_id")),rs.getString("shop_reply"));
        };
    }
    private String select() {
        return "SELECT r.*,(SELECT count(*) FROM review.helpful_votes v WHERE v.review_id=r.id) AS helpful_count,"+
                "EXISTS(SELECT 1 FROM review.helpful_votes v WHERE v.review_id=r.id AND v.user_id=?) AS helpful_by_me FROM review.product_reviews r ";
    }
    public ReviewResponse get(UUID id,String viewer) {
        return jdbc.query(select()+"WHERE r.id=?",mapper(viewer),viewer,id).stream().findFirst()
                .orElseThrow(() -> new NotFoundException("Không tìm thấy đánh giá"));
    }
    @Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public ReviewResponse.Page list(String product,String viewer,int page,int size,ReviewResponse.Filter filter) {
        int safePage=Math.max(0,page),safeSize=Math.clamp(size,1,50);
        String condition=" WHERE r.status='PUBLISHED' AND r.product_id=?"+switch(filter) {
            case ALL -> "";
            case WITH_IMAGES -> " AND EXISTS(SELECT 1 FROM review.published_images i WHERE i.review_id=r.id)";
            case FIVE_STARS -> " AND r.rating=5";
            case MEASURED -> " AND (r.height_cm IS NOT NULL OR r.weight_kg IS NOT NULL)";
        };
        long total=jdbc.queryForObject("SELECT count(*) FROM review.product_reviews r"+condition,Long.class,product);
        var content=jdbc.query(select()+condition+" ORDER BY r.created_at DESC,r.id LIMIT ? OFFSET ?",mapper(viewer),viewer,product,safeSize,(long)safePage*safeSize);
        var counts=new LinkedHashMap<Integer,Long>(); for(int star=1;star<=5;star++) counts.put(star,0L);
        jdbc.query("SELECT rating,count(*) AS n FROM review.product_reviews WHERE status='PUBLISHED' AND product_id=? GROUP BY rating",rs -> {
            counts.put(rs.getInt("rating"),rs.getLong("n"));
        },product);
        long count=counts.values().stream().mapToLong(Long::longValue).sum();
        double sum=counts.entrySet().stream().mapToDouble(entry -> entry.getKey()*entry.getValue()).sum();
        return new ReviewResponse.Page(content,safePage,safeSize,total,total==0?0:(int)((total+safeSize-1)/safeSize),
                new ReviewResponse.Summary(count,count==0?0:sum/count,counts));
    }
    @Transactional
    public ReviewResponse create(String user,String product,ReviewRequest input) {
        lockOwner(user);
        var ids=jdbc.query("SELECT id FROM review.product_reviews WHERE user_id=? AND order_id=? AND product_id=? AND selected_size=? AND selected_color=?",
                (rs,row)->rs.getObject(1,UUID.class),user,input.orderId(),product,input.selectedSize(),input.selectedColor());
        UUID[] sourceIds=input.images().toArray(UUID[]::new);
        if(!ids.isEmpty()) {
            UUID existing=ids.getFirst();
            var match=jdbc.queryForObject("SELECT rating=? AND comment=? AND fit=? AND height_cm IS NOT DISTINCT FROM ? AND weight_kg IS NOT DISTINCT FROM ? AND source_image_ids=? AS same FROM review.product_reviews WHERE id=?",
                    Boolean.class,input.rating(),input.comment().trim(),input.fit().name(),input.heightCm(),input.weightKg(),sourceIds,existing);
            if(!Boolean.TRUE.equals(match)) throw new ConflictException("Phân loại trong đơn đã được đánh giá. Bạn có thể xóa đánh giá cũ để viết lại");
            return get(existing,user);
        }
        // Snapshot only explicitly published, owner-held photo bytes. Deleting a
        // private original later cannot silently change a published review.
        var photos=new ArrayList<byte[]>();
        for(UUID source:sourceIds) {
            var bytes=jdbc.query("SELECT payload FROM media.images WHERE id=? AND user_id=? AND purpose IN ('REVIEW','ATTACHMENT') FOR SHARE",
                    (rs,row)->rs.getBytes(1),source,user);
            if(bytes.isEmpty()) throw new NotFoundException("Ảnh không còn trong kho hoặc không thuộc tài khoản của bạn");
            photos.add(bytes.getFirst());
        }
        UUID id=UUID.randomUUID();
        jdbc.update("INSERT INTO review.product_reviews(id,user_id,order_id,product_id,selected_size,selected_color,rating,comment,fit,height_cm,weight_kg,source_image_ids) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)",
                id,user,input.orderId(),product,input.selectedSize(),input.selectedColor(),input.rating(),input.comment().trim(),input.fit().name(),input.heightCm(),input.weightKg(),sourceIds);
        for(int index=0;index<photos.size();index++) jdbc.update("INSERT INTO review.published_images(id,review_id,position,payload) VALUES (?,?,?,?)",UUID.randomUUID(),id,index,photos.get(index));
        return get(id,user);
    }
    @Transactional
    public ReviewResponse helpful(UUID id,String user,boolean helpful) {
        lockOwner(user);
        String author=jdbc.query("SELECT user_id FROM review.product_reviews WHERE id=? AND status='PUBLISHED' FOR KEY SHARE",(rs,row)->rs.getString(1),id)
                .stream().findFirst().orElseThrow(() -> new NotFoundException("Không tìm thấy đánh giá"));
        if(author.equals(user)) throw new ConflictException("Không thể tự bình chọn cho đánh giá của mình");
        if(helpful) jdbc.update("INSERT INTO review.helpful_votes(review_id,user_id) VALUES (?,?) ON CONFLICT DO NOTHING",id,user);
        else jdbc.update("DELETE FROM review.helpful_votes WHERE review_id=? AND user_id=?",id,user);
        return get(id,user);
    }
    public void delete(UUID id,String user) {
        if(jdbc.update("DELETE FROM review.product_reviews WHERE id=? AND user_id=?",id,user)==0)
            throw new NotFoundException("Không tìm thấy đánh giá của bạn");
    }
    public byte[] image(UUID review,UUID image) {
        return jdbc.query("SELECT i.payload FROM review.published_images i JOIN review.product_reviews r ON r.id=i.review_id WHERE i.id=? AND i.review_id=? AND r.status='PUBLISHED'",(rs,row)->rs.getBytes(1),image,review)
                .stream().findFirst().orElseThrow(() -> new NotFoundException("Không tìm thấy ảnh đánh giá"));
    }
}
