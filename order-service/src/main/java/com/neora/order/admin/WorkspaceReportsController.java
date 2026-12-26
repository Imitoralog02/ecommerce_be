package com.neora.order.admin;

import com.neora.order.ordering.*;
import com.neora.order.fulfillment.AdminOrderController;
import com.neora.shared.admin.AdminOperations;
import com.neora.shared.admin.ReportDataScope;
import com.neora.shared.security.AuthenticatedUser;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;
import java.sql.Timestamp;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;

@RestController
public class WorkspaceReportsController {
    private final JdbcTemplate jdbc;
    private final OrderRepository orders;
    public WorkspaceReportsController(JdbcTemplate jdbc,OrderRepository orders) { this.jdbc=jdbc;this.orders=orders; }
    public Object report(AuthenticatedUser user,LocalDate from,LocalDate to) {return report(user,from,to,ReportDataScope.BUSINESS);}
    @GetMapping("/api/v1/admin/reports/workspace")
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Object report(@AuthenticationPrincipal AuthenticatedUser user,@RequestParam LocalDate from,@RequestParam LocalDate to,@RequestParam(defaultValue="BUSINESS") ReportDataScope dataScope) {
        AdminOperations.require(user);
        if(to.isBefore(from)||to.isAfter(from.plusDays(365)))throw new IllegalArgumentException("Chọn tối đa 366 ngày.");
        long length=ChronoUnit.DAYS.between(from,to)+1;
        var start=timestamp(from); var end=timestamp(to.plusDays(1));
        var previousFrom=from.minusDays(length); var previousTo=from.minusDays(1);
        var recent=orders.searchVisible(0,6,"",null,null,null,from,to,dataScope).content().stream().map(order->new AdminOrderController.AdminOrder(order.userId(),OrderResponse.from(order))).toList();
        return Map.ofEntries(Map.entry("from",from.toString()),Map.entry("to",to.toString()),Map.entry("timezone","UTC"),Map.entry("dataScope",dataScope.name()),
                Map.entry("current",summary(start,end,dataScope)),Map.entry("previous",summary(timestamp(previousFrom),timestamp(from),dataScope)),
                Map.entry("daily",daily(from,to,dataScope)),Map.entry("previousDaily",daily(previousFrom,previousTo,dataScope)),Map.entry("recentOrders",recent),
                Map.entry("statuses",jdbc.queryForList(scopedOrders(dataScope)+"SELECT status,count(*) AS count FROM scoped_orders WHERE status<>'ABANDONED' AND created_at>=? AND created_at<? GROUP BY status ORDER BY status",start,end)),
                Map.entry("payments",jdbc.queryForList(scopedOrders(dataScope)+"SELECT payment_type,count(*) AS count,COALESCE(sum(total),0) AS ordered_value FROM scoped_orders WHERE status<>'ABANDONED' AND created_at>=? AND created_at<? GROUP BY payment_type ORDER BY count DESC,payment_type",start,end)),
                Map.entry("channels",jdbc.queryForList(scopedOrders(dataScope)+"SELECT CASE WHEN m.order_id IS NULL THEN 'CUSTOMER' ELSE 'ADMIN' END AS channel,count(*) AS count FROM scoped_orders o LEFT JOIN admin.manual_orders m ON m.order_id=o.id WHERE o.status<>'ABANDONED' AND o.created_at>=? AND o.created_at<? GROUP BY channel ORDER BY channel",start,end)),
                Map.entry("products",jdbc.queryForList(scopedOrders(dataScope)+"""
                    SELECT i.product_id,max(i.title) AS title,sum(i.quantity) AS units,sum(i.subtotal) AS item_value
                    FROM ordering.order_items i JOIN scoped_orders o ON o.id=i.order_id
                    WHERE o.status='DELIVERED' AND o.created_at>=? AND o.created_at<?
                    GROUP BY i.product_id ORDER BY units DESC,i.product_id
                    """,start,end)),
                Map.entry("areas",jdbc.queryForList(scopedOrders(dataScope)+"""
                    SELECT COALESCE(NULLIF(btrim(split_part(address_line,',',-1)),''),'Chưa có khu vực') AS area,
                           count(*) AS orders,COALESCE(sum(total),0) AS ordered_value
                    FROM scoped_orders WHERE status<>'ABANDONED' AND created_at>=? AND created_at<?
                    GROUP BY area ORDER BY orders DESC,area LIMIT 20
                    """,start,end)));
    }
    private String scopedOrders(ReportDataScope scope) {
        return "WITH scoped_orders AS (SELECT scope_order.* FROM ordering.orders scope_order WHERE "
                +scope.predicate("scope_order.user_id")+") ";
    }
    private Timestamp timestamp(LocalDate date) { return Timestamp.from(date.atStartOfDay(ZoneOffset.UTC).toInstant()); }
    private Object summary(Timestamp from,Timestamp to,ReportDataScope dataScope) {
        var result=jdbc.queryForMap(scopedOrders(dataScope)+"SELECT count(*) AS orders,COALESCE(sum(total),0) AS ordered_value,count(DISTINCT user_id) AS customers,count(*) FILTER(WHERE status='DELIVERED') AS delivered FROM scoped_orders WHERE status<>'ABANDONED' AND created_at>=? AND created_at<?",from,to);
        result.putAll(jdbc.queryForMap(scopedOrders(dataScope)+"SELECT count(*) AS cod_receipts,COALESCE(sum(amount_collected),0) AS collected FROM payment.cod_collections c JOIN scoped_orders o ON o.id=c.order_id WHERE c.status='COLLECTED' AND NOT legacy_unverified AND collected_at>=? AND collected_at<?",from,to));
        return result;
    }
    private Object daily(LocalDate from,LocalDate to,ReportDataScope dataScope) {
        return jdbc.queryForList(scopedOrders(dataScope)+"""
            SELECT d.day::date::text AS day,COALESCE(o.orders,0) AS orders,COALESCE(o.ordered_value,0) AS ordered_value,COALESCE(c.collected,0) AS collected
            FROM generate_series(?::date,?::date,interval '1 day') d(day)
            LEFT JOIN (SELECT (created_at AT TIME ZONE 'UTC')::date AS day,count(*) AS orders,sum(total) AS ordered_value
                       FROM scoped_orders WHERE status<>'ABANDONED' AND created_at>=? AND created_at<? GROUP BY day) o ON o.day=d.day::date
            LEFT JOIN (SELECT (collected_at AT TIME ZONE 'UTC')::date AS day,sum(amount_collected) AS collected
                       FROM payment.cod_collections c JOIN scoped_orders o ON o.id=c.order_id WHERE c.status='COLLECTED' AND NOT legacy_unverified AND collected_at>=? AND collected_at<? GROUP BY day) c ON c.day=d.day::date
            ORDER BY d.day
            """,from,to,timestamp(from),timestamp(to.plusDays(1)),timestamp(from),timestamp(to.plusDays(1)));
    }
    public Object productSales(AuthenticatedUser user) {return productSales(user,ReportDataScope.BUSINESS);}
    @GetMapping("/api/v1/admin/orders/product-sales")
    public Object productSales(@AuthenticationPrincipal AuthenticatedUser user,@RequestParam(defaultValue="BUSINESS") ReportDataScope dataScope) {
        AdminOperations.require(user);
        return jdbc.queryForList(scopedOrders(dataScope)+"SELECT i.product_id,sum(i.quantity) AS units FROM ordering.order_items i JOIN scoped_orders o ON o.id=i.order_id WHERE o.status='DELIVERED' GROUP BY i.product_id ORDER BY i.product_id");
    }
    public Object customers(AuthenticatedUser user,String userIds) {return customers(user,userIds,ReportDataScope.BUSINESS);}
    @GetMapping("/api/v1/admin/orders/customer-summary")
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Object customers(@AuthenticationPrincipal AuthenticatedUser user,@RequestParam String userIds,@RequestParam(defaultValue="BUSINESS") ReportDataScope dataScope) {
        AdminOperations.require(user);
        var ids=Arrays.stream(userIds.split(",")).map(String::trim).filter(value->!value.isEmpty()).distinct().toArray(String[]::new);
        if(ids.length==0||ids.length>100||Arrays.stream(ids).anyMatch(value->value.length()>100))throw new IllegalArgumentException("Chọn từ 1 đến 100 khách hàng.");
        return jdbc.queryForList(scopedOrders(dataScope)+"""
            SELECT ids.id AS user_id,count(o.id) AS order_count,COALESCE(sum(o.total) FILTER(WHERE o.status='DELIVERED'),0) AS delivered_value,
              COALESCE(sum(c.amount_collected) FILTER(WHERE c.status='COLLECTED' AND NOT c.legacy_unverified),0) AS collected,
              max(o.created_at) AS last_order_at
            FROM unnest(?::text[]) ids(id) LEFT JOIN scoped_orders o ON o.user_id=ids.id AND o.status<>'ABANDONED'
            LEFT JOIN payment.cod_collections c ON c.order_id=o.id GROUP BY ids.id ORDER BY ids.id
            """,(Object)ids);
    }
}
