package com.neora.order.admin;

import com.neora.shared.admin.AdminOperations;
import com.neora.shared.admin.ReportDataScope;
import com.neora.shared.error.NotFoundException;
import com.neora.shared.security.AuthenticatedUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;

@RestController
public class OrderReportsController {
    private final JdbcTemplate jdbc;
    public OrderReportsController(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public Object report(AuthenticatedUser user,LocalDate from,LocalDate to){return report(user,from,to,ReportDataScope.BUSINESS);}
    private String scopedOrders(ReportDataScope scope) {
        return "WITH scoped_orders AS (SELECT scope_order.* FROM ordering.orders scope_order WHERE "
                +scope.predicate("scope_order.user_id")+") ";
    }
    @GetMapping("/api/v1/admin/reports/orders") public Object report(@AuthenticationPrincipal AuthenticatedUser user,@RequestParam LocalDate from,@RequestParam LocalDate to,@RequestParam(defaultValue="BUSINESS") ReportDataScope dataScope){
        AdminOperations.require(user);if(to.isBefore(from)||to.isAfter(from.plusDays(365)))throw new IllegalArgumentException("Chọn khoảng ngày tối đa 366 ngày");
        var start=Timestamp.from(from.atStartOfDay(ZoneOffset.UTC).toInstant());var end=Timestamp.from(to.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant());
        var orders=jdbc.queryForList(scopedOrders(dataScope)+"SELECT (created_at AT TIME ZONE 'UTC')::date::text AS day,count(*) AS orders,COALESCE(sum(total),0) AS ordered_value FROM scoped_orders WHERE created_at>=? AND created_at<? AND status<>'ABANDONED' GROUP BY day ORDER BY day",start,end);
        var cod=jdbc.queryForList(scopedOrders(dataScope)+"SELECT (collected_at AT TIME ZONE 'UTC')::date::text AS day,count(*) AS receipts,COALESCE(sum(amount_collected),0) AS collected FROM payment.cod_collections c JOIN scoped_orders o ON o.id=c.order_id WHERE c.status='COLLECTED' AND NOT legacy_unverified AND collected_at>=? AND collected_at<? GROUP BY day ORDER BY day",start,end);
        return Map.of("from",from,"to",to,"timezone","UTC","dataScope",dataScope.name(),"orders",orders,"cod",cod);
    }
    public record Note(@NotNull @Size(max=3000) String note){}
    @GetMapping("/api/v1/admin/order-notes/{id}") public Object note(@AuthenticationPrincipal AuthenticatedUser user,@PathVariable String id){AdminOperations.require(user);exists(id);return jdbc.queryForList("SELECT note,updated_by,updated_at FROM admin.order_notes WHERE order_id=?",id).stream().findFirst().orElse(Map.of("note",""));}
    @PutMapping("/api/v1/admin/order-notes/{id}") @Transactional public Object note(@AuthenticationPrincipal AuthenticatedUser user,@PathVariable String id,@Valid @RequestBody Note input){AdminOperations.require(user);exists(id);jdbc.update("INSERT INTO admin.order_notes(order_id,note,updated_by) VALUES (?,?,?) ON CONFLICT(order_id) DO UPDATE SET note=EXCLUDED.note,updated_by=EXCLUDED.updated_by,updated_at=CURRENT_TIMESTAMP",id,input.note().trim(),user.id());AdminOperations.audit(jdbc,user.id(),"ORDER_NOTE",id);return note(user,id);}
    private void exists(String id){if(!Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM ordering.orders WHERE id=?)",Boolean.class,id)))throw new NotFoundException("Không tìm thấy đơn hàng");}
}
