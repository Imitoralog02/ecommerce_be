package com.neora.auth.admin;

import com.neora.shared.admin.AccountPolicyChecker;
import com.neora.shared.security.AuthenticatedUser;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;

@Service
public class AccountPolicyService implements AccountPolicyChecker {
    private final JdbcTemplate jdbc;
    public AccountPolicyService(JdbcTemplate jdbc) {this.jdbc=jdbc;}
    public Map<String,Object> account(String id) {
        return jdbc.queryForList("SELECT id,role,enabled,admin_scope,security_version FROM account.users WHERE id=?",id).stream().findFirst().orElseThrow(()->new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Tài khoản không còn hoạt động"));
    }
    @Override public void check(AuthenticatedUser user,String path,String method) {
        var row=account(user.id());
        if(!Boolean.TRUE.equals(row.get("enabled")) || !user.role().equals(row.get("role")) || ((Number)row.get("security_version")).longValue()!=user.tokenVersion()) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Phiên đã bị thu hồi");
        boolean orderHistory="ADMIN".equals(row.get("role")) && method.equals("GET") && path.matches("/api/v1/orders/[^/]+/(events|payment)");
        if(!path.startsWith("/api/v1/admin/") && !path.endsWith("/fulfillment") && !orderHistory) return;
        if(!"ADMIN".equals(row.get("role"))) throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Cần quyền quản trị");
        if(path.equals("/api/v1/admin/access") && method.equals("GET")) return;
        String scope=(String)row.get("admin_scope");if(scope.equals("OWNER"))return;
        boolean read=method.equals("GET");
        boolean allowed=switch(scope) {
            case "OPERATIONS" -> orderHistory || path.startsWith("/api/v1/admin/orders") || path.startsWith("/api/v1/admin/order-notes") || path.endsWith("/fulfillment") || path.startsWith("/api/v1/admin/returns") || path.startsWith("/api/v1/admin/reports") || read && path.startsWith("/api/v1/admin/customers");
            case "CATALOG" -> read && path.equals("/api/v1/admin/orders/product-sales") || List.of("/api/v1/admin/products","/api/v1/admin/categories","/api/v1/admin/catalog-images","/api/v1/admin/banners","/api/v1/admin/storefront-config","/api/v1/admin/flash-sales","/api/v1/admin/warehouses").stream().anyMatch(path::startsWith);
            case "SUPPORT" -> orderHistory || path.equals("/api/v1/admin/customers/recipients") && method.equals("POST") || List.of("/api/v1/admin/reviews","/api/v1/admin/tickets","/api/v1/admin/campaigns","/api/v1/admin/promotions").stream().anyMatch(path::startsWith) || read && (path.startsWith("/api/v1/admin/customers") || path.startsWith("/api/v1/admin/orders"));
            default -> false;
        };
        // Catalog/product lookup supports relevant workflows without granting writes.
        if(read && path.startsWith("/api/v1/admin/products")) allowed=true;
        if(!allowed)throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Vai trò nhân viên không được phép thực hiện thao tác này");
    }
    public void owner(AuthenticatedUser user) {check(user,"/api/v1/admin/staff","PUT");if(!"OWNER".equals(account(user.id()).get("admin_scope")))throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Chỉ chủ quản trị được quản lý nhân viên");}
}
