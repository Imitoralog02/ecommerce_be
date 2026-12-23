package com.neora.customer.admin;

import com.neora.shared.admin.AdminOperations;
import com.neora.shared.error.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;
import java.util.*;

@Repository
public class CustomerAdminRepository {
    private final JdbcTemplate jdbc;private final ObjectMapper mapper;
    public CustomerAdminRepository(JdbcTemplate jdbc,ObjectMapper mapper){this.jdbc=jdbc;this.mapper=mapper;}
    @Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public AdminOperations.Page<Map<String,Object>> reviews(String product,String status,int page,int size){
        page=Math.max(0,page);size=Math.clamp(size,1,50);String where=" WHERE true";var args=new ArrayList<Object>();if(product!=null&&!product.isBlank()){where+=" AND product_id=?";args.add(product);}if(status!=null&&!status.isBlank()){where+=" AND status=?";args.add(status);}
        long count=jdbc.queryForObject("SELECT count(*) FROM review.product_reviews"+where,Long.class,args.toArray());args.add(size);args.add((long)page*size);
        var rows=jdbc.queryForList("SELECT id,product_id,user_id,order_id,rating,comment,selected_size,selected_color,status,shop_reply,moderation_reason,created_at FROM review.product_reviews"+where+" ORDER BY created_at DESC,id LIMIT ? OFFSET ?",args.toArray());
        rows.forEach(row->row.put("imageIds",jdbc.query("SELECT id FROM review.published_images WHERE review_id=? ORDER BY position",(rs,n)->rs.getString(1),row.get("id"))));return AdminOperations.page(rows,page,size,count);
    }
    @Transactional public void moderate(UUID id,CustomerAdminController.ReviewEdit edit,String actor){
        if(jdbc.update("UPDATE review.product_reviews SET status=?,moderation_reason=? WHERE id=?",edit.status().name(),edit.reason().trim(),id)==0)throw new NotFoundException("Không tìm thấy đánh giá");AdminOperations.audit(jdbc,actor,"REVIEW_"+edit.status(),id.toString());
    }
    @Transactional public void reply(UUID id,String body,String actor){if(jdbc.update("UPDATE review.product_reviews SET shop_reply=? WHERE id=?",body.trim().isEmpty()?null:body.trim(),id)==0)throw new NotFoundException("Không tìm thấy đánh giá");AdminOperations.audit(jdbc,actor,"REVIEW_REPLY",id.toString());}
    public byte[] reviewImage(UUID review,UUID image){return jdbc.query("SELECT payload FROM review.published_images WHERE review_id=? AND id=?",(rs,n)->rs.getBytes(1),review,image).stream().findFirst().orElseThrow(()->new NotFoundException("Không tìm thấy ảnh đánh giá"));}
    private void ownerLock(String user){jdbc.update("INSERT INTO customer.customer_users(user_id) VALUES (?) ON CONFLICT DO NOTHING",user);jdbc.queryForObject("SELECT user_id FROM customer.customer_users WHERE user_id=? FOR UPDATE",String.class,user);}
    @Transactional public Map<String,Object> createTicket(String user,UUID key,CustomerAdminController.TicketCreate input){
        ownerLock(user);var existing=jdbc.queryForList("SELECT id,submission=?::jsonb AS same FROM support.tickets WHERE user_id=? AND request_key=?",mapper.writeValueAsString(input),user,key);
        if(!existing.isEmpty()){if(!Boolean.TRUE.equals(existing.getFirst().get("same")))throw new ConflictException("Mã yêu cầu đã dùng cho nội dung khác");return ticket((String)existing.getFirst().get("id"),user);}
        if(jdbc.queryForObject("SELECT count(*) FROM support.tickets WHERE user_id=?",Long.class,user)>=50)throw new ConflictException("Đã đạt hạn mức 50 ticket của tài khoản");
        var images=input.imageIds()==null?List.<UUID>of():input.imageIds();if(new HashSet<>(images).size()!=images.size())throw new IllegalArgumentException("Ảnh không được trùng");var bytes=new ArrayList<byte[]>();
        for(UUID source:images){var photos=jdbc.query("SELECT payload FROM media.images WHERE id=? AND user_id=? AND purpose IN ('ATTACHMENT','RETURN_EVIDENCE') FOR SHARE",(rs,n)->rs.getBytes(1),source,user);if(photos.isEmpty())throw new NotFoundException("Ảnh không thuộc tài khoản hoặc không còn tồn tại");bytes.add(photos.getFirst());}
        long usage=jdbc.queryForObject("SELECT COALESCE(sum(octet_length(i.payload)),0) FROM support.images i JOIN support.tickets t ON t.id=i.ticket_id WHERE t.user_id=?",Long.class,user);
        if(usage+bytes.stream().mapToLong(b->b.length).sum()>50L*1024*1024)throw new ConflictException("Ảnh đính kèm ticket đã đạt hạn mức 50 MB");
        String id=UUID.randomUUID().toString();jdbc.update("INSERT INTO support.tickets(id,user_id,request_key,submission,order_id,subject,topic,status,priority) VALUES (?,?,?,?::jsonb,?,?,?,'OPEN','MEDIUM')",id,user,key,mapper.writeValueAsString(input),input.orderId(),input.subject().trim(),input.topic().name());
        jdbc.update("INSERT INTO support.messages(id,ticket_id,actor_id,actor_type,request_key,body) VALUES (?,?,?,'CUSTOMER',?,?)",UUID.randomUUID().toString(),id,user,key,input.message().trim());
        for(int i=0;i<bytes.size();i++)jdbc.update("INSERT INTO support.images(id,ticket_id,position,payload) VALUES (?,?,?,?)",UUID.randomUUID().toString(),id,i,bytes.get(i));
        return ticket(id,user);
    }
    @Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Map<String,Object> ticket(String id,String user){
        var rows=jdbc.queryForList("SELECT id,user_id,order_id,subject,topic,status,priority,created_at,updated_at FROM support.tickets WHERE id=?"+(user==null?"":" AND user_id=?"),user==null?new Object[]{id}:new Object[]{id,user});if(rows.isEmpty())throw new NotFoundException("Không tìm thấy ticket của bạn");var row=rows.getFirst();
        row.put("messages",jdbc.queryForList("SELECT id,actor_type,body,created_at FROM support.messages WHERE ticket_id=? ORDER BY created_at,id",id));row.put("imageIds",jdbc.query("SELECT id FROM support.images WHERE ticket_id=? ORDER BY position",(rs,n)->rs.getString(1),id));return row;
    }
    public AdminOperations.Page<Map<String,Object>> tickets(String user,String status,int page,int size){
        page=Math.max(0,page);size=Math.clamp(size,1,50);String where=" WHERE true";var args=new ArrayList<Object>();if(user!=null){where+=" AND user_id=?";args.add(user);}if(status!=null&&!status.isBlank()){where+=" AND status=?";args.add(status);}
        long count=jdbc.queryForObject("SELECT count(*) FROM support.tickets"+where,Long.class,args.toArray());args.add(size);args.add((long)page*size);
        return AdminOperations.page(jdbc.queryForList("SELECT id,user_id,order_id,subject,topic,status,priority,created_at,updated_at FROM support.tickets"+where+" ORDER BY updated_at DESC,id LIMIT ? OFFSET ?",args.toArray()),page,size,count);
    }
    @Transactional public Map<String,Object> message(String id,String owner,String actor,boolean admin,UUID key,String body){
        if(jdbc.queryForList("SELECT id FROM support.tickets WHERE id=? FOR UPDATE",id).isEmpty())throw new NotFoundException("Không tìm thấy ticket");var ticket=ticket(id,owner);
        var previous=jdbc.queryForList("SELECT body FROM support.messages WHERE ticket_id=? AND actor_id=? AND request_key=?",id,actor,key);
        if(!previous.isEmpty()){if(!body.trim().equals(previous.getFirst().get("body")))throw new ConflictException("Mã tin nhắn đã dùng cho nội dung khác");return ticket(id,owner);}
        if(jdbc.queryForObject("SELECT count(*) FROM support.messages WHERE ticket_id=?",Integer.class,id)>=500)throw new ConflictException("Ticket đã đạt hạn mức 500 tin nhắn");
        jdbc.update("INSERT INTO support.messages(id,ticket_id,actor_id,actor_type,request_key,body) VALUES (?,?,?,?,?,?)",UUID.randomUUID().toString(),id,actor,admin?"ADMIN":"CUSTOMER",key,body.trim());
        jdbc.update("UPDATE support.tickets SET updated_at=CURRENT_TIMESTAMP,status=? WHERE id=?",admin?"IN_PROGRESS":"RESOLVED".equals(ticket.get("status"))?"OPEN":ticket.get("status"),id);
        if(admin)AdminOperations.audit(jdbc,actor,"TICKET_REPLY",id);return ticket(id,owner);
    }
    @Transactional public Map<String,Object> status(String id,CustomerAdminController.TicketUpdate input,String actor){ticket(id,null);jdbc.update("UPDATE support.tickets SET status=?,priority=?,updated_at=CURRENT_TIMESTAMP WHERE id=?",input.status().name(),input.priority().name(),id);AdminOperations.audit(jdbc,actor,"TICKET_"+input.status(),id);return ticket(id,null);}
    public byte[] ticketImage(String id,String image,String user){ticket(id,user);return jdbc.query("SELECT payload FROM support.images WHERE id=? AND ticket_id=?",(rs,n)->rs.getBytes(1),image,id).stream().findFirst().orElseThrow(()->new NotFoundException("Không tìm thấy ảnh ticket"));}
    public List<Map<String,Object>> audit(int page){return jdbc.queryForList("SELECT * FROM admin.audit_events ORDER BY created_at DESC,id LIMIT 100 OFFSET ?",(long)Math.max(0,page)*100);}
}
