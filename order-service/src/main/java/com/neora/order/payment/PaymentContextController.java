package com.neora.order.payment;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.math.BigDecimal;
import java.time.Instant;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

@RestController
public class PaymentContextController {
    private final JdbcTemplate jdbc;
    private final byte[] key;
    public PaymentContextController(JdbcTemplate jdbc,@Value("${app.internal-api-key}") String key){this.jdbc=jdbc;this.key=key.getBytes(StandardCharsets.UTF_8);}
    @GetMapping("/internal/orders/{id}/payment-context")
    public Context context(@PathVariable String id,@RequestHeader(value="X-Internal-Api-Key",required=false) String supplied){
        if(supplied==null||!MessageDigest.isEqual(key,supplied.getBytes(StandardCharsets.UTF_8)))throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return jdbc.query("SELECT * FROM ordering.orders WHERE id=? AND status<>'ABANDONED'",(rs,row)->new Context(id,rs.getString("user_id"),rs.getBigDecimal("total"),rs.getString("currency"),rs.getString("payment_type"),rs.getString("status"),rs.getString("inventory_state"),rs.getTimestamp("payment_expires_at")==null?null:rs.getTimestamp("payment_expires_at").toInstant()),id).stream().findFirst().orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
    public record Context(String orderId,String userId,BigDecimal amount,String currency,String method,String status,String inventoryState,Instant expiresAt){}
}
