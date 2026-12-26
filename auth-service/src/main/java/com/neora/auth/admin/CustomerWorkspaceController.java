package com.neora.auth.admin;

import com.neora.shared.admin.*;
import com.neora.shared.error.*;
import com.neora.shared.security.AuthenticatedUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
public class CustomerWorkspaceController {
    private final JdbcTemplate jdbc;
    private final AccountPolicyService policy;
    public CustomerWorkspaceController(JdbcTemplate jdbc,AccountPolicyService policy) {this.jdbc=jdbc;this.policy=policy;}
    public enum Group { ALL,NEW,VIP,ACTIVE,BLOCKED }
    public enum Tier { NEW,SILVER,GOLD,VIP }
    public record MembershipEdit(@Min(0) @Max(1000000) int delta,Tier tier,@NotBlank @Size(min=3,max=500) String reason) {}

    public Object directory(AuthenticatedUser user,int page,int size,String keyword,Group group) {
        return directory(user,page,size,keyword,group,ReportDataScope.BUSINESS);
    }

    @GetMapping("/api/v1/admin/customers/directory")
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Object directory(@AuthenticationPrincipal AuthenticatedUser user,@RequestParam(defaultValue="0") int page,
            @RequestParam(defaultValue="20") int size,@RequestParam(defaultValue="") String keyword,@RequestParam(defaultValue="ALL") Group group,
            @RequestParam(defaultValue="BUSINESS") ReportDataScope dataScope) {
        AdminOperations.require(user);
        int current=Math.max(0,page),limit=Math.clamp(size,1,100);
        String from=" FROM account.users u LEFT JOIN admin.customer_notes n ON n.user_id=u.id LEFT JOIN admin.customer_memberships m ON m.user_id=u.id WHERE u.role='CUSTOMER'";
        from+=" AND "+dataScope.predicate("u.id");
        var args=new ArrayList<Object>();
        String pattern=AdminSearch.pattern(keyword);
        if(!keyword.isBlank()){from+=" AND "+AdminSearch.contains("concat_ws(' ',u.id,u.email,u.full_name,u.phone)");args.add(pattern);}
        var summary=jdbc.queryForMap("SELECT count(*) AS total,count(*) FILTER(WHERE u.enabled) AS active,count(*) FILTER(WHERE NOT u.enabled) AS blocked,count(*) FILTER(WHERE u.created_at>=CURRENT_TIMESTAMP-interval '30 days') AS fresh,count(*) FILTER(WHERE m.tier='VIP') AS vip"+from,args.toArray());
        from+=switch(group){case ALL->"";case NEW->" AND u.created_at>=CURRENT_TIMESTAMP-interval '30 days'";case VIP->" AND m.tier='VIP'";case ACTIVE->" AND u.enabled";case BLOCKED->" AND NOT u.enabled";};
        long count=jdbc.queryForObject("SELECT count(*)"+from,Long.class,args.toArray());
        args.add(limit);args.add((long)current*limit);
        var rows=jdbc.queryForList("SELECT u.id,u.email,u.full_name,u.phone,u.enabled,u.created_at,COALESCE(n.note,'') AS note,COALESCE(m.tier,'NEW') AS tier,COALESCE(m.points,0) AS points"+from+" ORDER BY u.created_at DESC,u.id LIMIT ? OFFSET ?",args.toArray());
        return Map.of("customers",AdminOperations.page(rows,current,limit,count),"summary",summary,"searchScope","ALL","dataScope",dataScope.name());
    }
    @GetMapping("/api/v1/admin/customers/{id}/membership")
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Object membership(@AuthenticationPrincipal AuthenticatedUser user,@PathVariable String id,@RequestParam(defaultValue="0") int page) {
        AdminOperations.require(user);requireCustomer(id,false);
        var membership=jdbc.queryForMap("SELECT COALESCE(m.tier,'NEW') AS tier,COALESCE(m.points,0) AS points FROM account.users u LEFT JOIN admin.customer_memberships m ON m.user_id=u.id WHERE u.id=?",id);
        long count=jdbc.queryForObject("SELECT count(*) FROM admin.customer_membership_events WHERE user_id=?",Long.class,id);
        int current=Math.max(0,page);
        var history=jdbc.queryForList("SELECT id,actor_id,delta,reason,points_after,tier_after,created_at FROM admin.customer_membership_events WHERE user_id=? ORDER BY created_at DESC,id LIMIT 20 OFFSET ?",id,(long)current*20);
        return Map.of("membership",membership,"history",AdminOperations.page(history,current,20,count));
    }
    @GetMapping("/api/v1/admin/customers/membership/requests/{key}")
    public Object membershipReceipt(@AuthenticationPrincipal AuthenticatedUser actor,@PathVariable UUID key) {
        policy.owner(actor);
        return jdbc.queryForList("SELECT id,user_id,points_after,tier_after FROM admin.customer_membership_events WHERE actor_id=? AND request_key=?",actor.id(),key).stream().findFirst().orElseThrow(()->new NotFoundException("Chưa có kết quả ghi nhận điểm với mã yêu cầu này."));
    }
    @PostMapping("/api/v1/admin/customers/{id}/membership")
    @Transactional
    public Object edit(@AuthenticationPrincipal AuthenticatedUser actor,@PathVariable String id,@RequestHeader("Idempotency-Key") UUID key,@Valid @RequestBody MembershipEdit input) {
        policy.owner(actor);
        if(input.delta()<0||input.delta()>1000000||input.reason()==null||input.reason().trim().length()<3||input.reason().length()>500)throw new IllegalArgumentException("Kiểm tra số điểm và lý do (3–500 ký tự).");
        // Lock the actor first so retries of one key across different customers serialize too.
        jdbc.queryForObject("SELECT id FROM account.users WHERE id=? FOR UPDATE",String.class,actor.id());
        var previous=jdbc.queryForList("SELECT * FROM admin.customer_membership_events WHERE actor_id=? AND request_key=?",actor.id(),key);
        String tier=input.tier()==null?null:input.tier().name(),reason=input.reason().trim();
        if(!previous.isEmpty()) {
            var event=previous.getFirst();
            if(!id.equals(event.get("user_id"))||((Number)event.get("delta")).intValue()!=input.delta()||!Objects.equals(tier,event.get("requested_tier"))||!reason.equals(event.get("reason")))throw new ConflictException("Mã yêu cầu đã dùng cho nội dung khác.");
            return Map.of("points",event.get("points_after"),"tier",event.get("tier_after"));
        }
        requireCustomer(id,true);
        jdbc.update("INSERT INTO admin.customer_memberships(user_id) VALUES (?) ON CONFLICT DO NOTHING",id);
        var current=jdbc.queryForMap("SELECT points,tier FROM admin.customer_memberships WHERE user_id=? FOR UPDATE",id);
        long points=((Number)current.get("points")).longValue()+input.delta();
        if(points>Integer.MAX_VALUE)throw new ConflictException("Số điểm vượt giới hạn.");
        String nextTier=tier==null?current.get("tier").toString():tier;
        jdbc.update("UPDATE admin.customer_memberships SET points=?,tier=?,updated_at=CURRENT_TIMESTAMP WHERE user_id=?",points,nextTier,id);
        jdbc.update("INSERT INTO admin.customer_membership_events(id,actor_id,request_key,user_id,delta,requested_tier,reason,points_after,tier_after) VALUES (?,?,?,?,?,?,?,?,?)",UUID.randomUUID(),actor.id(),key,id,input.delta(),tier,reason,points,nextTier);
        AdminOperations.audit(jdbc,actor.id(),"CUSTOMER_MEMBERSHIP",id);
        return Map.of("points",points,"tier",nextTier);
    }
    private void requireCustomer(String id,boolean lock) {
        if(jdbc.queryForList("SELECT id FROM account.users WHERE id=? AND role='CUSTOMER'"+(lock?" FOR UPDATE":""),id).isEmpty())throw new NotFoundException("Không tìm thấy khách hàng.");
    }
}
