package com.neora.order.payment;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.math.BigDecimal;
import java.sql.Timestamp;

/** Payment is authoritative. This service only copies its verified delivery receipt. */
@Service
@ConditionalOnProperty(name="app.payment.remote-enabled",havingValue="true")
public class RemoteCodPaymentService extends CodPaymentService {
    private final OrderPaymentClient client;
    private final JdbcTemplate jdbc;
    public RemoteCodPaymentService(JdbcTemplate jdbc,OrderPaymentClient client){super(jdbc);this.jdbc=jdbc;this.client=client;}
    @Override public Payment get(String id){return client.cod(id);}
    @Override public void collect(String id,BigDecimal amount,String reference,String actor){
        if(amount==null||reference==null||reference.isBlank()||actor==null)throw new IllegalArgumentException("Cần thông tin thu COD");
        copy(client.collect(id,amount,reference,actor));
    }
    public void copy(Payment receipt){
        jdbc.update("""
                UPDATE payment.cod_collections SET amount_collected=?,currency=?,status=?,collection_reference=?,
                 collected_by=?,collected_at=?,legacy_unverified=?,updated_at=CURRENT_TIMESTAMP WHERE order_id=? AND amount_due=?
                """,receipt.amountCollected(),receipt.currency(),receipt.status(),receipt.collectionReference(),receipt.collectedBy(),receipt.collectedAt()==null?null:Timestamp.from(receipt.collectedAt()),receipt.legacyUnverified(),receipt.orderId(),receipt.amountDue());
    }
}
