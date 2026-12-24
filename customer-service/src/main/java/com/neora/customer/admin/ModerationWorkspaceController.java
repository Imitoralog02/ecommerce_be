package com.neora.customer.admin;

import com.neora.shared.admin.*;
import com.neora.shared.security.AuthenticatedUser;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
public class ModerationWorkspaceController {
    private final JdbcTemplate jdbc;
    public ModerationWorkspaceController(JdbcTemplate jdbc){this.jdbc=jdbc;}
    @GetMapping("/api/v1/admin/reviews/workspace")
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Object reviews(@AuthenticationPrincipal AuthenticatedUser user,@RequestParam(defaultValue="0") int page,
            @RequestParam(defaultValue="20") int size,@RequestParam(defaultValue="") String keyword,
            @RequestParam(defaultValue="") String status,@RequestParam(required=false) Integer rating) {
        AdminOperations.require(user);
        if(!status.isBlank()&&!List.of("PUBLISHED","PENDING","HIDDEN").contains(status))throw new IllegalArgumentException("Trạng thái đánh giá không hợp lệ.");
        if(rating!=null&&(rating<1||rating>5))throw new IllegalArgumentException("Chọn từ 1 đến 5 sao.");
        String where=" WHERE true";var args=new ArrayList<Object>();String pattern=AdminSearch.pattern(keyword);
        if(!keyword.isBlank()){where+=" AND "+AdminSearch.contains("concat_ws(' ',id,user_id,product_id,order_id,comment)");args.add(pattern);}
        if(rating!=null){where+=" AND rating=?";args.add(rating);}
        var summary=jdbc.queryForMap("SELECT count(*) AS total,count(*) FILTER(WHERE status='PENDING') AS pending,count(*) FILTER(WHERE status='PUBLISHED') AS published,count(*) FILTER(WHERE status='HIDDEN') AS hidden,COALESCE(avg(rating),0) AS average FROM review.product_reviews"+where,args.toArray());
        if(!status.isBlank()){where+=" AND status=?";args.add(status);}
        long count=jdbc.queryForObject("SELECT count(*) FROM review.product_reviews"+where,Long.class,args.toArray());
        int current=Math.max(0,page),limit=Math.clamp(size,1,100);args.add(limit);args.add((long)current*limit);
        var rows=jdbc.queryForList("SELECT id,product_id,user_id,order_id,rating,comment,status,shop_reply,moderation_reason,created_at FROM review.product_reviews"+where+" ORDER BY created_at DESC,id LIMIT ? OFFSET ?",args.toArray());
        rows.forEach(row->row.put("imageIds",jdbc.query("SELECT id FROM review.published_images WHERE review_id=? ORDER BY position",(rs,n)->rs.getString(1),row.get("id"))));
        return Map.of("page",AdminOperations.page(rows,current,limit,count),"summary",summary,"searchScope","ALL");
    }
    @GetMapping("/api/v1/admin/tickets/workspace")
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Object tickets(@AuthenticationPrincipal AuthenticatedUser user,@RequestParam(defaultValue="0") int page,
            @RequestParam(defaultValue="20") int size,@RequestParam(defaultValue="") String keyword,
            @RequestParam(defaultValue="") String status,@RequestParam(defaultValue="") String priority) {
        AdminOperations.require(user);
        if(!status.isBlank()&&!List.of("OPEN","IN_PROGRESS","RESOLVED").contains(status))throw new IllegalArgumentException("Trạng thái ticket không hợp lệ.");
        if(!priority.isBlank()&&!List.of("HIGH","MEDIUM","LOW").contains(priority))throw new IllegalArgumentException("Độ ưu tiên không hợp lệ.");
        String where=" WHERE true";var args=new ArrayList<Object>();String pattern=AdminSearch.pattern(keyword);
        if(!keyword.isBlank()){where+=" AND "+AdminSearch.contains("concat_ws(' ',id,user_id,order_id,subject,topic)");args.add(pattern);}
        if(!priority.isBlank()){where+=" AND priority=?";args.add(priority);}
        var summary=jdbc.queryForMap("SELECT count(*) AS total,count(*) FILTER(WHERE status='OPEN') AS open,count(*) FILTER(WHERE status='IN_PROGRESS') AS in_progress,count(*) FILTER(WHERE status='RESOLVED') AS resolved FROM support.tickets"+where,args.toArray());
        if(!status.isBlank()){where+=" AND status=?";args.add(status);}
        long count=jdbc.queryForObject("SELECT count(*) FROM support.tickets"+where,Long.class,args.toArray());
        int current=Math.max(0,page),limit=Math.clamp(size,1,100);args.add(limit);args.add((long)current*limit);
        var rows=jdbc.queryForList("SELECT id,user_id,order_id,subject,topic,status,priority,created_at,updated_at FROM support.tickets"+where+" ORDER BY updated_at DESC,id LIMIT ? OFFSET ?",args.toArray());
        return Map.of("page",AdminOperations.page(rows,current,limit,count),"summary",summary,"searchScope","ALL");
    }
}
