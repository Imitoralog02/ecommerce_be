package com.neora.order.ordering;

import com.neora.events.OrderEvent;
import com.neora.events.OrderEventType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import java.util.Map;

@Repository
public class OrderEventRepository {
    private final JdbcTemplate jdbc;
    public OrderEventRepository(JdbcTemplate jdbc) { this.jdbc=jdbc; }
    @Transactional
    public List<Claim> claimPending() {
        return jdbc.query("""
                WITH candidates AS (
                    SELECT e.event_id FROM ordering.order_events e
                    WHERE e.publish_required AND e.published_at IS NULL
                        AND (e.next_attempt_at IS NULL OR e.next_attempt_at<=CURRENT_TIMESTAMP)
                        AND (e.claimed_until IS NULL OR e.claimed_until<CURRENT_TIMESTAMP)
                        AND NOT EXISTS(SELECT 1 FROM ordering.order_events earlier
                            WHERE earlier.order_id=e.order_id AND earlier.sequence<e.sequence
                                AND earlier.publish_required AND earlier.published_at IS NULL)
                    ORDER BY e.occurred_at,e.event_id FOR UPDATE OF e SKIP LOCKED LIMIT 100
                )
                UPDATE ordering.order_events e SET claim_id=gen_random_uuid()::text,
                    claimed_until=CURRENT_TIMESTAMP+interval '30 seconds',attempts=attempts+1
                FROM candidates c WHERE e.event_id=c.event_id
                RETURNING e.*,e.payload->>'userId' AS user_id,(e.payload->>'total')::numeric AS total_amount
                """,(rs,row) -> new Claim(rs.getString("claim_id"),new OrderEvent(rs.getString("event_id"),
                OrderEventType.valueOf(rs.getString("event_type")),rs.getString("order_id"),rs.getString("user_id"),
                rs.getString("to_status"),rs.getBigDecimal("total_amount"),rs.getTimestamp("occurred_at").toInstant())));
    }
    public void acknowledge(Claim claim) {
        jdbc.update("""
                UPDATE ordering.order_events SET published_at=CURRENT_TIMESTAMP,claim_id=NULL,claimed_until=NULL,next_attempt_at=NULL
                WHERE event_id=? AND claim_id=? AND published_at IS NULL
                """,claim.event().eventId(),claim.claimId());
    }
    public void retry(Claim claim) {
        jdbc.update("""
                UPDATE ordering.order_events SET claim_id=NULL,claimed_until=NULL,
                    next_attempt_at=CURRENT_TIMESTAMP+make_interval(secs=>LEAST(300,power(2,LEAST(attempts,8))::int))
                WHERE event_id=? AND claim_id=? AND published_at IS NULL
                """,claim.event().eventId(),claim.claimId());
    }
    public List<History> history(String orderId) {
        return jdbc.query("""
                SELECT event_id,sequence,event_type,from_status,to_status,actor_type,actor_id,reason_code,occurred_at
                FROM ordering.order_events WHERE order_id=? ORDER BY sequence
                """,(rs,row) -> new History(rs.getString("event_id"),rs.getLong("sequence"),rs.getString("event_type"),
                rs.getString("from_status"),rs.getString("to_status"),rs.getString("actor_type"),rs.getString("actor_id"),
                rs.getString("reason_code"),rs.getTimestamp("occurred_at").toInstant()),orderId);
    }
    public record History(String eventId,long sequence,String eventType,String fromStatus,String toStatus,String actorType,
                          String actorId,String reasonCode,java.time.Instant occurredAt) {}
    public record Claim(String claimId,OrderEvent event) {}
}
