package com.neora.catalog.admin;

import com.neora.shared.admin.AdminOperations;
import com.neora.shared.error.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

@Service
public class CatalogImageService {
    private final JdbcTemplate jdbc;
    public CatalogImageService(JdbcTemplate jdbc) {this.jdbc=jdbc;}
    private Map<String,Object> metadata(Map<String,Object> row) {
        var out=new LinkedHashMap<String,Object>();out.put("id",row.get("id"));out.put("url","/api/v1/catalog-images/"+row.get("id"));out.put("width",row.get("width"));out.put("height",row.get("height"));out.put("archived",row.get("archived"));out.put("sizeBytes",row.get("size_bytes"));out.put("createdAt",row.get("created_at"));return out;
    }
    public List<Map<String,Object>> list(int page) {return jdbc.queryForList("SELECT id,width,height,archived,octet_length(payload) AS size_bytes,created_at FROM storefront.images ORDER BY created_at DESC,id LIMIT 50 OFFSET ?",(long)Math.max(0,page)*50).stream().map(this::metadata).toList();}
    @Transactional
    public Map<String,Object> create(String actor,UUID key,PublicImageNormalizer.Image image) {
        jdbc.update("INSERT INTO storefront.image_owners VALUES (?) ON CONFLICT DO NOTHING",actor);
        jdbc.queryForObject("SELECT actor_id FROM storefront.image_owners WHERE actor_id=? FOR UPDATE",String.class,actor);
        var old=jdbc.queryForList("SELECT *,octet_length(payload) AS size_bytes FROM storefront.images WHERE actor_id=? AND request_key=?",actor,key);
        if(!old.isEmpty()) {if(!Arrays.equals((byte[])old.getFirst().get("payload"),image.bytes()))throw new ConflictException("Mã upload đã dùng cho ảnh khác");return metadata(old.getFirst());}
        var usage=jdbc.queryForMap("SELECT count(*) AS n,COALESCE(sum(octet_length(payload)),0) AS bytes FROM storefront.images WHERE actor_id=?",actor);
        if(((Number)usage.get("n")).longValue()>=200 || ((Number)usage.get("bytes")).longValue()+image.bytes().length>200L*1024*1024) throw new ConflictException("Kho ảnh của tài khoản đã đạt hạn mức 200 ảnh / 200 MB");
        String id=UUID.randomUUID().toString();jdbc.update("INSERT INTO storefront.images(id,actor_id,request_key,payload,width,height) VALUES (?,?,?,?,?,?)",id,actor,key,image.bytes(),image.width(),image.height());AdminOperations.audit(jdbc,actor,"CATALOG_IMAGE_PUBLISH",id);
        return metadata(jdbc.queryForMap("SELECT id,width,height,archived,octet_length(payload) AS size_bytes,created_at FROM storefront.images WHERE id=?",id));
    }
    public byte[] bytes(String id) {return jdbc.query("SELECT payload FROM storefront.images WHERE id=? AND NOT archived",(rs,n)->rs.getBytes(1),id).stream().findFirst().orElseThrow(()->new NotFoundException("Không tìm thấy ảnh catalog"));}
    @Transactional public void archive(String id,boolean archive,String actor) {
        jdbc.query("SELECT id FROM storefront.images WHERE id=? FOR UPDATE",(rs,n)->rs.getString(1),id).stream().findFirst().orElseThrow(()->new NotFoundException("Không tìm thấy ảnh"));
        if(archive && (jdbc.queryForObject("SELECT count(*) FROM storefront.product_images WHERE image_id=?",Long.class,id)>0 || jdbc.queryForObject("SELECT count(*) FROM product.products WHERE image_path=?",Long.class,"/api/v1/catalog-images/"+id)>0 || jdbc.queryForObject("SELECT count(*) FROM storefront.banners WHERE image_id=?",Long.class,id)>0)) throw new ConflictException("Gỡ ảnh khỏi sản phẩm và banner trước khi ẩn. Các đường dẫn cũ cũng sẽ ngừng hiển thị");
        jdbc.update("UPDATE storefront.images SET archived=? WHERE id=?",archive,id);AdminOperations.audit(jdbc,actor,archive?"CATALOG_IMAGE_HIDE":"CATALOG_IMAGE_RESTORE",id);
    }
    public List<String> gallery(String product,boolean publicOnly) {
        if(publicOnly && jdbc.queryForObject("SELECT count(*) FROM product.products WHERE id=? AND active AND deleted_at IS NULL",Integer.class,product)!=1)throw new NotFoundException("Không tìm thấy sản phẩm");
        return jdbc.query("SELECT i.image_id FROM storefront.product_images i JOIN storefront.images a ON a.id=i.image_id WHERE i.product_id=? AND NOT a.archived ORDER BY i.position",(rs,n)->"/api/v1/catalog-images/"+rs.getString(1),product);
    }
    @Transactional public List<String> gallery(String product,List<String> ids,String actor) {
        jdbc.query("SELECT id FROM product.products WHERE id=? AND deleted_at IS NULL FOR UPDATE",(rs,n)->rs.getString(1),product).stream().findFirst().orElseThrow(()->new NotFoundException("Không tìm thấy sản phẩm"));
        if(ids.isEmpty() || ids.size()>8 || new HashSet<>(ids).size()!=ids.size())throw new IllegalArgumentException("Cần 1–8 ảnh khác nhau");
        for(String id:ids.stream().sorted().toList())jdbc.query("SELECT id FROM storefront.images WHERE id=? FOR SHARE",rs->null,id);
        for(String id:ids) if(jdbc.queryForObject("SELECT count(*) FROM storefront.images WHERE id=? AND NOT archived",Integer.class,id)!=1)throw new NotFoundException("Ảnh không tồn tại hoặc đã ẩn");
        if(jdbc.queryForObject("SELECT count(DISTINCT payload) FROM storefront.images WHERE id=ANY(?)",Integer.class,(Object)ids.toArray(String[]::new))!=ids.size())throw new IllegalArgumentException("Các ảnh của sản phẩm phải có nội dung khác nhau");
        jdbc.update("DELETE FROM storefront.product_images WHERE product_id=?",product);
        for(int i=0;i<ids.size();i++)jdbc.update("INSERT INTO storefront.product_images(product_id,image_id,position) VALUES (?,?,?)",product,ids.get(i),i);
        jdbc.update("UPDATE product.products SET image_path=?,updated_at=CURRENT_TIMESTAMP WHERE id=?","/api/v1/catalog-images/"+ids.getFirst(),product);AdminOperations.audit(jdbc,actor,"PRODUCT_GALLERY_SAVE",product);return gallery(product,false);
    }
}
