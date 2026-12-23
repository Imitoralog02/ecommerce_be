package com.neora.catalog.admin;

import com.neora.shared.admin.AdminOperations;
import com.neora.shared.error.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

@Repository
public class CatalogAdminRepository {
    private final JdbcTemplate jdbc;
    public CatalogAdminRepository(JdbcTemplate jdbc) { this.jdbc=jdbc; }
    private java.sql.Timestamp time(java.time.Instant value) {return value==null?null:java.sql.Timestamp.from(value);}
    public List<Map<String,Object>> categories() {
        return jdbc.queryForList("SELECT c.*,(SELECT count(*) FROM product.products p WHERE lower(p.category)=lower(c.name) AND p.deleted_at IS NULL) AS product_count FROM storefront.categories c ORDER BY c.position,c.name,c.id");
    }
    @Transactional
    public Map<String,Object> saveCategory(String id,CatalogAdminController.Category input,String actor) {
        jdbc.queryForList("SELECT id FROM storefront.categories ORDER BY id FOR UPDATE");
        String name=input.name().trim();String old=null;
        if(id!=null) old=jdbc.query("SELECT name FROM storefront.categories WHERE id=?",(rs,n)->rs.getString(1),id).stream().findFirst().orElseThrow(()->new NotFoundException("Không tìm thấy danh mục"));
        if(input.parentId()!=null) {
            if(jdbc.queryForObject("SELECT count(*) FROM storefront.categories WHERE id=?",Integer.class,input.parentId())!=1) throw new NotFoundException("Không tìm thấy danh mục cha");
            if(id!=null && Boolean.TRUE.equals(jdbc.queryForObject("WITH RECURSIVE tree AS (SELECT id FROM storefront.categories WHERE id=? UNION ALL SELECT c.id FROM storefront.categories c JOIN tree t ON c.parent_id=t.id) SELECT EXISTS(SELECT 1 FROM tree WHERE id=?)",Boolean.class,id,input.parentId()))) throw new ConflictException("Danh mục cha không thể là chính nó hoặc danh mục con");
        }
        if(id==null) {id=UUID.randomUUID().toString();jdbc.update("INSERT INTO storefront.categories(id,name,parent_id,description,position,visible) VALUES (?,?,?,?,?,?)",id,name,input.parentId(),input.description().trim(),input.position(),input.visible());}
        else {
            jdbc.update("UPDATE storefront.categories SET name=?,parent_id=?,description=?,position=?,visible=?,updated_at=CURRENT_TIMESTAMP WHERE id=?",name,input.parentId(),input.description().trim(),input.position(),input.visible(),id);
            if(!old.equals(name)) {
                jdbc.update("UPDATE product.products SET category=?,updated_at=CURRENT_TIMESTAMP WHERE lower(category)=lower(?)",name,old);
                jdbc.update("UPDATE storefront.banners SET target_value=?,updated_at=CURRENT_TIMESTAMP WHERE target_type='CATEGORY' AND lower(target_value)=lower(?)",name,old);
            }
        }
        AdminOperations.audit(jdbc,actor,"CATEGORY_SAVE",id);return jdbc.queryForMap("SELECT * FROM storefront.categories WHERE id=?",id);
    }
    @Transactional
    public void deleteCategory(String id,String actor) {
        var row=jdbc.queryForList("SELECT * FROM storefront.categories WHERE id=? FOR UPDATE",id);if(row.isEmpty()) throw new NotFoundException("Không tìm thấy danh mục");
        if(jdbc.queryForObject("SELECT count(*) FROM product.products WHERE lower(category)=lower(?)",Long.class,row.getFirst().get("name"))>0 || jdbc.queryForObject("SELECT count(*) FROM storefront.categories WHERE parent_id=?",Long.class,id)>0) throw new ConflictException("Chuyển sản phẩm và danh mục con trước khi xóa danh mục");
        if(jdbc.queryForObject("SELECT count(*) FROM storefront.banners WHERE target_type='CATEGORY' AND lower(target_value)=lower(?)",Long.class,row.getFirst().get("name"))>0)throw new ConflictException("Đổi đích banner trước khi xóa danh mục");
        jdbc.update("DELETE FROM storefront.categories WHERE id=?",id);AdminOperations.audit(jdbc,actor,"CATEGORY_DELETE",id);
    }
    @Transactional
    public void archiveProduct(String id,boolean archive,String actor) {
        var rows=jdbc.queryForList("SELECT id,active FROM product.products WHERE id=? FOR UPDATE",id);if(rows.isEmpty()) throw new NotFoundException("Không tìm thấy sản phẩm");
        if(archive && Boolean.TRUE.equals(rows.getFirst().get("active"))) throw new ConflictException("Tắt mở bán trước khi chuyển sản phẩm vào thùng lưu trữ");
        if(archive && jdbc.queryForObject("SELECT count(*) FROM inventory.inventory_reservations r JOIN inventory.inventory_variants v ON v.id=r.variant_id WHERE v.product_id=?",Long.class,id)>0) throw new ConflictException("Sản phẩm còn số lượng đang giữ cho đơn");
        jdbc.update("UPDATE product.products SET active=false,deleted_at=CASE WHEN ? THEN COALESCE(deleted_at,CURRENT_TIMESTAMP) ELSE NULL END,updated_at=CURRENT_TIMESTAMP WHERE id=?",archive,id);
        AdminOperations.audit(jdbc,actor,archive?"PRODUCT_ARCHIVE":"PRODUCT_RESTORE",id);
    }
    public List<Map<String,Object>> archivedProducts() {return jdbc.queryForList("SELECT id,title,piece_number,deleted_at FROM product.products WHERE deleted_at IS NOT NULL ORDER BY deleted_at DESC,id");}
    public List<Map<String,Object>> banners(boolean publicOnly) {
        String condition=publicOnly?" WHERE b.active AND (b.starts_at IS NULL OR b.starts_at<=CURRENT_TIMESTAMP) AND (b.ends_at IS NULL OR b.ends_at>CURRENT_TIMESTAMP)":"";
        return jdbc.queryForList("SELECT b.*,(SELECT count(*) FROM storefront.banner_clicks c WHERE c.banner_id=b.id) AS reported_clicks FROM storefront.banners b"+condition+" ORDER BY b.position,b.id");
    }
    @Transactional
    public Map<String,Object> saveBanner(String id,CatalogAdminController.Banner b,String actor) {
        if(b.startsAt()!=null && b.endsAt()!=null && !b.endsAt().isAfter(b.startsAt())) throw new IllegalArgumentException("Ngày kết thúc phải sau ngày bắt đầu");
        if(b.imageId()!=null)jdbc.query("SELECT id FROM storefront.images WHERE id=? FOR SHARE",rs->null,b.imageId());
        if(b.imageId()!=null && jdbc.queryForObject("SELECT count(*) FROM storefront.images WHERE id=? AND NOT archived",Integer.class,b.imageId())!=1) throw new NotFoundException("Không tìm thấy ảnh catalog đang sử dụng");
        if(b.targetType()==CatalogAdminController.Target.PRODUCT && jdbc.queryForObject("SELECT count(*) FROM product.products WHERE id=? AND deleted_at IS NULL",Integer.class,b.targetValue())!=1) throw new NotFoundException("Không tìm thấy sản phẩm đích");
        if(b.targetType()==CatalogAdminController.Target.CATEGORY && jdbc.queryForObject("SELECT count(*) FROM storefront.categories WHERE name=?",Integer.class,b.targetValue())!=1) throw new NotFoundException("Không tìm thấy danh mục đích");
        if(id==null) { id=UUID.randomUUID().toString();jdbc.update("INSERT INTO storefront.banners(id,title,subtitle,cta_text,badge_text,theme,image_id,target_type,target_value,position,active,starts_at,ends_at) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)",id,b.title().trim(),b.subtitle().trim(),b.ctaText().trim(),b.badgeText().trim(),b.theme().name(),b.imageId(),b.targetType().name(),b.targetValue(),b.position(),b.active(),time(b.startsAt()),time(b.endsAt())); }
        else if(jdbc.update("UPDATE storefront.banners SET title=?,subtitle=?,cta_text=?,badge_text=?,theme=?,image_id=?,target_type=?,target_value=?,position=?,active=?,starts_at=?,ends_at=?,updated_at=CURRENT_TIMESTAMP WHERE id=?",b.title().trim(),b.subtitle().trim(),b.ctaText().trim(),b.badgeText().trim(),b.theme().name(),b.imageId(),b.targetType().name(),b.targetValue(),b.position(),b.active(),time(b.startsAt()),time(b.endsAt()),id)==0) throw new NotFoundException("Không tìm thấy banner");
        AdminOperations.audit(jdbc,actor,"BANNER_SAVE",id);return jdbc.queryForMap("SELECT * FROM storefront.banners WHERE id=?",id);
    }
    @Transactional public void deleteBanner(String id,String actor) {
        if(jdbc.update("UPDATE storefront.banners SET active=false WHERE id=?",id)==0)throw new NotFoundException("Không tìm thấy banner");
        // Keep click history; deletion is a reversible archive represented as inactive.
        AdminOperations.audit(jdbc,actor,"BANNER_DISABLE",id);
    }
    public void click(String id,UUID key) {
        jdbc.update("INSERT INTO storefront.banner_clicks(banner_id,event_key) SELECT id,? FROM storefront.banners WHERE id=? AND active AND (starts_at IS NULL OR starts_at<=CURRENT_TIMESTAMP) AND (ends_at IS NULL OR ends_at>CURRENT_TIMESTAMP) ON CONFLICT DO NOTHING",key,id);
    }
    public Map<String,Object> settings() {return jdbc.queryForMap("SELECT app_name,support_email,hotline,low_stock_threshold FROM storefront.settings WHERE id=1");}
    @Transactional public Map<String,Object> settings(CatalogAdminController.Settings input,String actor) {jdbc.update("UPDATE storefront.settings SET app_name=?,support_email=?,hotline=?,low_stock_threshold=? WHERE id=1",input.appName().trim(),input.supportEmail().trim(),input.hotline().trim(),input.lowStockThreshold());AdminOperations.audit(jdbc,actor,"SETTINGS_SAVE","storefront");return settings();}
    public List<Map<String,Object>> audit(int page) {return jdbc.queryForList("SELECT * FROM admin.audit_events ORDER BY created_at DESC,id LIMIT 100 OFFSET ?",(long)Math.max(0,page)*100);}
}
