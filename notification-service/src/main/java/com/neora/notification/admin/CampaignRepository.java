package com.neora.notification.admin;

import com.neora.shared.admin.AdminOperations;
import com.neora.shared.error.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;
import java.util.*;

@Repository
public class CampaignRepository {
    private final JdbcTemplate jdbc;private final ObjectMapper mapper;
    public CampaignRepository(JdbcTemplate jdbc,ObjectMapper mapper){this.jdbc=jdbc;this.mapper=mapper;}
    public List<Map<String,Object>> list(int page){return jdbc.queryForList("SELECT c.id,c.title,c.message,c.status,c.actor_id,c.created_at,c.sent_at,(SELECT count(*) FROM inbox.campaign_recipients r WHERE r.campaign_id=c.id) AS recipients,(SELECT count(*) FROM inbox.campaign_recipients r JOIN inbox.notifications n ON n.id=r.notification_id WHERE r.campaign_id=c.id AND n.is_read) AS read_count FROM inbox.campaigns c ORDER BY c.created_at DESC,c.id LIMIT 50 OFFSET ?",(long)Math.max(0,page)*50);}
    public Map<String,Object> get(String id){return jdbc.queryForList("SELECT id,title,message,status,actor_id,created_at,sent_at FROM inbox.campaigns WHERE id=?",id).stream().findFirst().orElseThrow(()->new NotFoundException("Không tìm thấy chiến dịch"));}
    public Map<String,Object> existing(String actor,UUID key,CampaignController.Draft input){var rows=jdbc.queryForList("SELECT id,submission=?::jsonb AS same FROM inbox.campaigns WHERE actor_id=? AND request_key=?",mapper.writeValueAsString(input),actor,key);if(rows.isEmpty())return null;if(!Boolean.TRUE.equals(rows.getFirst().get("same")))throw new ConflictException("Mã tạo chiến dịch đã dùng cho nội dung khác");return get(rows.getFirst().get("id").toString());}
    @Transactional public Map<String,Object> create(String actor,UUID key,CampaignController.Draft input,List<String> users){
        // Serializes retries without locking or writing any customer account.
        jdbc.execute("SET LOCAL lock_timeout='10s'");
        jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended(?,0))",rs->null,actor+key);
        var existing=jdbc.queryForList("SELECT id,submission=?::jsonb AS same FROM inbox.campaigns WHERE actor_id=? AND request_key=?",mapper.writeValueAsString(input),actor,key);
        if(!existing.isEmpty()){if(!Boolean.TRUE.equals(existing.getFirst().get("same")))throw new ConflictException("Mã tạo chiến dịch đã dùng cho nội dung khác");return get((String)existing.getFirst().get("id"));}
        String id=UUID.randomUUID().toString();
        jdbc.update("INSERT INTO inbox.campaigns(id,actor_id,request_key,submission,title,message,status) VALUES (?,?,?,?::jsonb,?,?,'DRAFT')",id,actor,key,mapper.writeValueAsString(input),input.title().trim(),input.message().trim());
        for(String user:users)jdbc.update("INSERT INTO inbox.campaign_recipients(campaign_id,user_id,notification_id) VALUES (?,?,?)",id,user,UUID.randomUUID().toString());
        AdminOperations.audit(jdbc,actor,"CAMPAIGN_DRAFT",id);return get(id);
    }
    public List<String> recipients(String id){get(id);return jdbc.query("SELECT user_id FROM inbox.campaign_recipients WHERE campaign_id=? ORDER BY user_id",(rs,n)->rs.getString(1),id);}
    @Transactional public Map<String,Object> send(String actor,String id,List<String> stillEnabled){
        jdbc.query("SELECT id FROM inbox.campaigns WHERE id=? FOR UPDATE",rs->null,id);var campaign=get(id);
        if("SENT".equals(campaign.get("status")))return campaign;
        if(!"DRAFT".equals(campaign.get("status")))throw new ConflictException("Chỉ gửi được chiến dịch nháp");
        if(!new HashSet<>(stillEnabled).equals(new HashSet<>(recipients(id))))throw new ConflictException("Nhóm khách hàng đã thay đổi; hãy tạo nháp mới");
        jdbc.update("INSERT INTO inbox.notifications(id,user_id,type,title,message,reference_id,is_read,created_at) SELECT r.notification_id,r.user_id,'PROMOTION',c.title,c.message,NULL,false,CURRENT_TIMESTAMP FROM inbox.campaign_recipients r JOIN inbox.campaigns c ON c.id=r.campaign_id WHERE c.id=?",id);
        jdbc.update("UPDATE inbox.campaigns SET status='SENT',sent_at=CURRENT_TIMESTAMP WHERE id=?",id);
        AdminOperations.audit(jdbc,actor,"CAMPAIGN_SENT",id);return get(id);
    }
    @Transactional public void cancel(String actor,String id){jdbc.query("SELECT id FROM inbox.campaigns WHERE id=? FOR UPDATE",rs->null,id);var row=get(id);if("SENT".equals(row.get("status")))throw new ConflictException("Không thể thu hồi thông báo đã gửi");jdbc.update("UPDATE inbox.campaigns SET status='CANCELLED' WHERE id=?",id);AdminOperations.audit(jdbc,actor,"CAMPAIGN_CANCEL",id);}
}
