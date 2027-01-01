package com.neora.payment;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
import java.util.*;

/** Query lost notifications; a local timeout is never proof that money was not paid. */
@Component
@ConditionalOnProperty(name="app.workers.enabled",havingValue="true",matchIfMissing=true)
public class SePayReconciliation {
    private final JdbcTemplate jdbc;
    private final SePayGateway sepay;
    private final SePayNotifications notifications;
    private final ObjectMapper json;
    private final boolean enabled;
    public SePayReconciliation(JdbcTemplate jdbc,SePayGateway sepay,SePayNotifications notifications,ObjectMapper json,@org.springframework.beans.factory.annotation.Value("${SEPAY_RECONCILIATION_ENABLED:true}") boolean enabled){this.jdbc=jdbc;this.sepay=sepay;this.notifications=notifications;this.json=json;this.enabled=enabled;}
    @Scheduled(fixedDelayString="${app.payment.reconcile-ms:30000}")
    public void reconcile(){
        if(!enabled)return;
        var rows=jdbc.queryForList("SELECT id,invoice,environment FROM payment.attempts WHERE status IN('PENDING','EXPIRED','CANCELLED') AND created_at>CURRENT_TIMESTAMP-interval '7 days' AND (next_check_at IS NULL OR next_check_at<CURRENT_TIMESTAMP) ORDER BY COALESCE(next_check_at,created_at) LIMIT 20");
        for(var row:rows){
            // No local locks held across the provider HTTP call.
            try{
                var environment=SePayGateway.Environment.valueOf(row.get("environment").toString());
                if(!sepay.configured(environment))continue;
                var order=sepay.query(row.get("invoice").toString(),environment);
                if(order!=null && order.path("order_status").asString().equals("CAPTURED")){
                    for(var transaction:order.path("transactions")){
                        if(transaction.path("transaction_type").asString().equals("PAYMENT")&&transaction.path("transaction_status").asString().equals("APPROVED")){
                            var payload=json.createObjectNode();payload.put("notification_type","ORDER_PAID");payload.set("order",order);payload.set("transaction",transaction);
                            notifications.accept(payload,environment);
                        }
                    }
                }
            }catch(RuntimeException retryLater){ /* Durable attempt remains queryable, with bounded retry below. */ }
            jdbc.update("UPDATE payment.attempts SET next_check_at=CURRENT_TIMESTAMP+interval '5 minutes' WHERE id=?",row.get("id"));
        }
    }
}
