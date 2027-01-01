package com.neora.order.payment;

import com.neora.shared.error.ConflictException;
import com.neora.shared.error.NotFoundException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.time.Instant;

@Service
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="app.payment.remote-enabled",havingValue="false",matchIfMissing=true)
public class CodPaymentService {
    private final JdbcTemplate jdbc;
    public CodPaymentService(JdbcTemplate jdbc) { this.jdbc=jdbc; }
    public Payment get(String orderId) {
        return jdbc.query("SELECT * FROM payment.cod_collections WHERE order_id=?",(rs,row) -> new Payment(
                rs.getString("order_id"),rs.getBigDecimal("amount_due"),rs.getBigDecimal("amount_collected"),
                rs.getString("currency"),rs.getString("status"),rs.getString("collection_reference"),
                rs.getString("collected_by"),rs.getTimestamp("collected_at")==null ? null:rs.getTimestamp("collected_at").toInstant(),
                rs.getBoolean("legacy_unverified")),orderId).stream().findFirst()
                .orElseThrow(() -> new NotFoundException("Không tìm thấy thông tin COD"));
    }
    @Transactional
    public void collect(String orderId,BigDecimal amount,String reference,String actor) {
        if(amount==null || reference==null || reference.isBlank() || reference.length()>100 || actor==null || actor.isBlank())
            throw new IllegalArgumentException("Cần số tiền, tham chiếu và người xác nhận thu COD");
        jdbc.query("SELECT order_id FROM payment.cod_collections WHERE order_id=? FOR UPDATE",rs -> null,orderId);
        Payment payment=get(orderId);
        if(payment.amountDue().compareTo(amount)!=0) throw new IllegalArgumentException("Tiền COD phải bằng tổng tiền đơn hàng");
        if(payment.status().equals("COLLECTED")) {
            if(!reference.trim().equals(payment.collectionReference())) throw new ConflictException("Đơn đã xác nhận COD với tham chiếu khác");
            return;
        }
        if(!payment.status().equals("NOT_COLLECTED")) throw new ConflictException("Không thể thu COD cho đơn đã hủy");
        jdbc.update("""
                UPDATE payment.cod_collections SET status='COLLECTED',amount_collected=?,collection_reference=?,
                    collected_by=?,collected_at=CURRENT_TIMESTAMP,updated_at=CURRENT_TIMESTAMP,legacy_unverified=false WHERE order_id=?
                """,amount,reference.trim(),actor,orderId);
    }
    public record Payment(String orderId,BigDecimal amountDue,BigDecimal amountCollected,String currency,String status,
                          String collectionReference,String collectedBy,Instant collectedAt,boolean legacyUnverified) {}
}
