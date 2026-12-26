package com.neora.customer.admin;
import com.neora.shared.admin.AdminOperations;
import com.neora.shared.admin.ReportDataScope;
import com.neora.shared.security.AuthenticatedUser;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.time.*;
import java.sql.Timestamp;
import java.util.Map;
@RestController
public class RefundReportController {
    private final JdbcTemplate jdbc;public RefundReportController(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public Object report(AuthenticatedUser user,LocalDate from,LocalDate to){return report(user,from,to,ReportDataScope.BUSINESS);}
    @GetMapping("/api/v1/admin/reports/refunds") public Object report(@AuthenticationPrincipal AuthenticatedUser user,@RequestParam LocalDate from,@RequestParam LocalDate to,@RequestParam(defaultValue="BUSINESS") ReportDataScope dataScope){AdminOperations.require(user);if(to.isBefore(from)||to.isAfter(from.plusDays(365)))throw new IllegalArgumentException("Chọn khoảng ngày tối đa 366 ngày");return Map.of("timezone","UTC","dataScope",dataScope.name(),"refunds",jdbc.queryForList("SELECT (e.created_at AT TIME ZONE 'UTC')::date::text AS day,count(*) AS refunds,COALESCE(sum(r.refund_amount),0) AS refunded FROM aftersale.requests r JOIN aftersale.events e ON e.request_id=r.id AND e.status='REFUND_RECORDED' WHERE "+dataScope.predicate("r.user_id")+" AND r.status='REFUND_RECORDED' AND e.created_at>=? AND e.created_at<? GROUP BY day ORDER BY day",Timestamp.from(from.atStartOfDay(ZoneOffset.UTC).toInstant()),Timestamp.from(to.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant())));}
}
