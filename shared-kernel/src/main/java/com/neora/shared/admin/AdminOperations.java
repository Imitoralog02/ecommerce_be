package com.neora.shared.admin;

import com.neora.shared.security.AuthenticatedUser;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import java.util.*;

public final class AdminOperations {
    private AdminOperations() {}
    public static void require(AuthenticatedUser user) {
        if(user==null || !"ADMIN".equals(user.role())) throw new AccessDeniedException("Chỉ quản trị viên được thực hiện thao tác này");
    }
    public static void audit(JdbcTemplate jdbc,String actor,String action,String resource) {
        jdbc.update("INSERT INTO admin.audit_events(id,actor_id,action,resource_id) VALUES (?,?,?,?)",UUID.randomUUID().toString(),actor,action,resource);
    }
    public record Page<T>(List<T> content,int page,int size,long totalElements,int totalPages) {}
    public static <T> Page<T> page(List<T> content,int page,int size,long count) { return new Page<>(content,page,size,count,count==0?0:(int)((count+size-1)/size)); }
}
