package com.neora.auth.admin;

import com.neora.auth.session.RefreshTokenService;
import com.neora.shared.admin.AdminOperations;
import com.neora.shared.security.AuthenticatedUser;
import com.neora.shared.error.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
public class AdminAccountsController {
    private final JdbcTemplate jdbc;private final RefreshTokenService sessions;private final AccountPolicyService policy;
    public AdminAccountsController(JdbcTemplate jdbc,RefreshTokenService sessions,AccountPolicyService policy){this.jdbc=jdbc;this.sessions=sessions;this.policy=policy;}
    public record CustomerEdit(@NotBlank @Size(max=100) String fullName,@Size(max=20) String phone,@NotNull @Size(max=3000) String note){}
    public record Enabled(boolean enabled){} public enum Scope {OWNER,OPERATIONS,CATALOG,SUPPORT}
    public record StaffGrant(@NotBlank @Email String email,@NotNull Scope scope){}
    public record StaffUpdate(@NotNull Scope scope,boolean enabled){}
    @GetMapping("/api/v1/auth/session-check") public ResponseEntity<Void> check(@AuthenticationPrincipal AuthenticatedUser user,@RequestParam String path,@RequestParam String method){policy.check(user,path,method);return ResponseEntity.ok().cacheControl(CacheControl.noStore()).build();}
    @GetMapping("/api/v1/admin/customers") public ResponseEntity<AdminOperations.Page<Map<String,Object>>> customers(@AuthenticationPrincipal AuthenticatedUser user,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,@RequestParam(defaultValue="") String keyword){AdminOperations.require(user);return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(list("CUSTOMER",page,size,keyword));}
    private AdminOperations.Page<Map<String,Object>> list(String role,int page,int size,String keyword){
        page=Math.max(0,page);size=Math.clamp(size,1,100);String q="%"+keyword.trim().toLowerCase(Locale.ROOT).replace("\\","\\\\").replace("%","\\%").replace("_","\\_")+"%";
        String where=" WHERE u.role=? AND (lower(u.email) LIKE ? ESCAPE '\\' OR lower(u.full_name) LIKE ? ESCAPE '\\')";
        long count=jdbc.queryForObject("SELECT count(*) FROM account.users u"+where,Long.class,role,q,q);
        var rows=jdbc.queryForList("SELECT u.id,u.email,u.full_name,u.phone,u.role,u.enabled,u.admin_scope,u.created_at,COALESCE(n.note,'') AS note FROM account.users u LEFT JOIN admin.customer_notes n ON n.user_id=u.id"+where+" ORDER BY u.created_at DESC,u.id LIMIT ? OFFSET ?",role,q,q,size,(long)page*size);
        return AdminOperations.page(rows,page,size,count);
    }
    @PutMapping("/api/v1/admin/customers/{id}") @Transactional public void customer(@AuthenticationPrincipal AuthenticatedUser actor,@PathVariable String id,@Valid @RequestBody CustomerEdit edit){AdminOperations.require(actor);policy.owner(actor);if(jdbc.update("UPDATE account.users SET full_name=?,phone=?,updated_at=CURRENT_TIMESTAMP WHERE id=? AND role='CUSTOMER'",edit.fullName().trim(),edit.phone(),id)==0)throw new NotFoundException("Không tìm thấy khách hàng");jdbc.update("INSERT INTO admin.customer_notes(user_id,note,updated_by) VALUES (?,?,?) ON CONFLICT(user_id) DO UPDATE SET note=EXCLUDED.note,updated_by=EXCLUDED.updated_by,updated_at=CURRENT_TIMESTAMP",id,edit.note().trim(),actor.id());AdminOperations.audit(jdbc,actor.id(),"CUSTOMER_EDIT",id);}
    @PatchMapping("/api/v1/admin/customers/{id}/enabled") @Transactional public void enabled(@AuthenticationPrincipal AuthenticatedUser actor,@PathVariable String id,@RequestBody Enabled edit){policy.owner(actor);if(jdbc.update("UPDATE account.users SET enabled=?,security_version=security_version+1,updated_at=CURRENT_TIMESTAMP WHERE id=? AND role='CUSTOMER'",edit.enabled(),id)==0)throw new NotFoundException("Không tìm thấy khách hàng");sessions.revokeAll(id);AdminOperations.audit(jdbc,actor.id(),"CUSTOMER_ACCESS",id);}
    @GetMapping("/api/v1/admin/staff") public List<Map<String,Object>> staff(@AuthenticationPrincipal AuthenticatedUser user){policy.owner(user);return list("ADMIN",0,100,"").content();}
    @PostMapping("/api/v1/admin/staff") @Transactional public void grant(@AuthenticationPrincipal AuthenticatedUser actor,@Valid @RequestBody StaffGrant input){policy.owner(actor);lock();policy.owner(actor);var target=jdbc.queryForList("SELECT id,role FROM account.users WHERE lower(email)=lower(?) FOR UPDATE",input.email().trim());if(target.isEmpty())throw new NotFoundException("Tài khoản cần đăng ký trước khi được cấp quyền. Không tạo mật khẩu thay người dùng");String id=(String)target.getFirst().get("id");if(id.equals(actor.id()))throw new ConflictException("Không tự thay đổi quyền của mình");if("ADMIN".equals(target.getFirst().get("role")))throw new ConflictException("Tài khoản đã là nhân viên");jdbc.update("UPDATE account.users SET role='ADMIN',admin_scope=?,enabled=true,security_version=security_version+1,updated_at=CURRENT_TIMESTAMP WHERE id=?",input.scope().name(),id);sessions.revokeAll(id);AdminOperations.audit(jdbc,actor.id(),"STAFF_GRANT_"+input.scope(),id);}
    @PutMapping("/api/v1/admin/staff/{id}") @Transactional public void staff(@AuthenticationPrincipal AuthenticatedUser actor,@PathVariable String id,@Valid @RequestBody StaffUpdate input){policy.owner(actor);lock();policy.owner(actor);if(id.equals(actor.id()))throw new ConflictException("Không tự đổi quyền hoặc khóa chính mình");var current=jdbc.queryForList("SELECT enabled,admin_scope FROM account.users WHERE id=? AND role='ADMIN' FOR UPDATE",id);if(current.isEmpty())throw new NotFoundException("Không tìm thấy nhân viên");lastOwner(current.getFirst(),input.enabled() && input.scope()==Scope.OWNER);jdbc.update("UPDATE account.users SET enabled=?,admin_scope=?,security_version=security_version+1,updated_at=CURRENT_TIMESTAMP WHERE id=?",input.enabled(),input.scope().name(),id);sessions.revokeAll(id);AdminOperations.audit(jdbc,actor.id(),"STAFF_UPDATE_"+input.scope(),id);}
    @DeleteMapping("/api/v1/admin/staff/{id}") @Transactional @ResponseStatus(HttpStatus.NO_CONTENT) public void revoke(@AuthenticationPrincipal AuthenticatedUser actor,@PathVariable String id){policy.owner(actor);lock();policy.owner(actor);if(id.equals(actor.id()))throw new ConflictException("Không tự thu hồi quyền của mình");var current=jdbc.queryForList("SELECT enabled,admin_scope FROM account.users WHERE id=? AND role='ADMIN' FOR UPDATE",id);if(current.isEmpty())throw new NotFoundException("Không tìm thấy nhân viên");lastOwner(current.getFirst(),false);jdbc.update("UPDATE account.users SET role='CUSTOMER',admin_scope='OWNER',security_version=security_version+1,updated_at=CURRENT_TIMESTAMP WHERE id=?",id);sessions.revokeAll(id);AdminOperations.audit(jdbc,actor.id(),"STAFF_REVOKE",id);}
    @GetMapping("/api/v1/admin/access") public Map<String,Object> access(@AuthenticationPrincipal AuthenticatedUser user){AdminOperations.require(user);return Map.of("id",user.id(),"scope",policy.account(user.id()).get("admin_scope"));}
    @GetMapping("/api/v1/admin/customers/{id}") public Map<String,Object> customer(@AuthenticationPrincipal AuthenticatedUser user,@PathVariable String id){AdminOperations.require(user);return jdbc.queryForList("SELECT u.id,u.email,u.full_name,u.phone,u.role,u.enabled,u.created_at,COALESCE(n.note,'') AS note FROM account.users u LEFT JOIN admin.customer_notes n ON n.user_id=u.id WHERE u.id=? AND u.role='CUSTOMER'",id).stream().findFirst().orElseThrow(()->new NotFoundException("Không tìm thấy khách hàng"));}
    public record RecipientIds(@NotEmpty @Size(max=5000) List<@NotBlank @Size(max=100) String> customerIds){}
    @PostMapping("/api/v1/admin/customers/recipients") public List<String> recipients(@AuthenticationPrincipal AuthenticatedUser user,@Valid @RequestBody RecipientIds input){AdminOperations.require(user);var ids=new LinkedHashSet<>(input.customerIds());var result=jdbc.query("SELECT id FROM account.users WHERE role='CUSTOMER' AND enabled AND id=ANY(?) ORDER BY id",(rs,n)->rs.getString(1),(Object)ids.toArray(String[]::new));if(result.size()!=ids.size())throw new ConflictException("Một số khách hàng không còn hoạt động; hãy kiểm tra nhóm nhận");return result;}
    private void lock(){jdbc.queryForObject("SELECT id FROM admin.policy_lock WHERE id=1 FOR UPDATE",Integer.class);}
    private void lastOwner(Map<String,Object> row,boolean remainsOwner){if(Boolean.TRUE.equals(row.get("enabled")) && "OWNER".equals(row.get("admin_scope")) && !remainsOwner && jdbc.queryForObject("SELECT count(*) FROM account.users WHERE role='ADMIN' AND enabled AND admin_scope='OWNER'",Integer.class)<=1)throw new ConflictException("Phải giữ ít nhất một chủ quản trị hoạt động");}
    @GetMapping("/api/v1/admin/audit/accounts") public List<Map<String,Object>> audit(@AuthenticationPrincipal AuthenticatedUser user,@RequestParam(defaultValue="0") int page){policy.owner(user);return jdbc.queryForList("SELECT * FROM admin.audit_events ORDER BY created_at DESC,id LIMIT 100 OFFSET ?",(long)Math.max(0,page)*100);}
}

