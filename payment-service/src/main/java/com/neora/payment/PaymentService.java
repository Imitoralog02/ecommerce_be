package com.neora.payment;

import com.neora.shared.error.*;
import com.neora.shared.security.AuthenticatedUser;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import tools.jackson.databind.ObjectMapper;

@Service
public class PaymentService {
    private final JdbcTemplate jdbc;
    private final OrderContextClient orders;
    private final SePayGateway sepay;
    private final ObjectMapper json;
    public PaymentService(JdbcTemplate jdbc,OrderContextClient orders,SePayGateway sepay,ObjectMapper json){this.jdbc=jdbc;this.orders=orders;this.sepay=sepay;this.json=json;}
    public OrderContextClient.Context context(String id,AuthenticatedUser user){
        var order=orders.get(id);
        if(order==null||order.status().equals("ABANDONED")||(user!=null&&!order.userId().equals(user.id())&&!user.role().equals("ADMIN")))throw new NotFoundException("Không tìm thấy đơn hàng");
        return order;
    }
    public void register(OrderContextClient.Context order){
        jdbc.update("INSERT INTO payment.order_context(order_id,user_id,amount,currency,method,order_status,expires_at) VALUES(?,?,?,?,?,?,?) ON CONFLICT DO NOTHING",order.orderId(),order.userId(),order.amount(),order.currency(),order.method(),order.status(),timestamp(order.expiresAt()));
        var saved=jdbc.queryForMap("SELECT * FROM payment.order_context WHERE order_id=? FOR UPDATE",order.orderId());
        if(!order.userId().equals(saved.get("user_id"))||order.amount().compareTo((BigDecimal)saved.get("amount"))!=0||!order.currency().equals(saved.get("currency"))||!order.method().equals(saved.get("method")))throw new ConflictException("Order payment terms changed");
        jdbc.update("UPDATE payment.order_context SET order_status=?,expires_at=? WHERE order_id=?",order.status(),timestamp(order.expiresAt()),order.orderId());
    }
    @Transactional
    public CodPayment cod(String id){
        var order=context(id,null);register(order);
        if(!order.method().equals("CASH_ON_DELIVERY")&&!order.method().equals("COD"))throw new ConflictException("Đơn không dùng COD");
        jdbc.update("INSERT INTO payment.cod_collections(order_id,amount_due,status) VALUES(?,?,?) ON CONFLICT DO NOTHING",id,order.amount(),order.status().equals("CANCELLED")?"VOID":"NOT_COLLECTED");
        if(order.status().equals("CANCELLED"))jdbc.update("UPDATE payment.cod_collections SET status='VOID',updated_at=CURRENT_TIMESTAMP WHERE order_id=? AND status='NOT_COLLECTED'",id);
        return readCod(id);
    }
    private CodPayment readCod(String id){
        return jdbc.queryForObject("SELECT * FROM payment.cod_collections WHERE order_id=?",(rs,row)->new CodPayment(id,rs.getBigDecimal("amount_due"),rs.getBigDecimal("amount_collected"),rs.getString("currency"),rs.getString("status"),rs.getString("collection_reference"),rs.getString("collected_by"),rs.getTimestamp("collected_at")==null?null:rs.getTimestamp("collected_at").toInstant(),rs.getBoolean("legacy_unverified")),id);
    }
    @Transactional
    public CodPayment collect(String id,BigDecimal amount,String reference,String actor){
        var order=context(id,null);cod(id);
        if(amount==null||amount.compareTo(order.amount())!=0||reference==null||reference.isBlank()||actor==null||actor.isBlank())throw new IllegalArgumentException("Cần đúng số tiền, tham chiếu và người thu COD");
        var saved=readCod(id);
        if(saved.status().equals("COLLECTED")){if(!reference.trim().equals(saved.collectionReference()))throw new ConflictException("Đơn đã thu COD với tham chiếu khác");return saved;}
        if(!List.of("SHIPPED","DELIVERED").contains(order.status())||!saved.status().equals("NOT_COLLECTED"))throw new ConflictException("Đơn chưa ở trạng thái được thu COD");
        jdbc.update("UPDATE payment.cod_collections SET status='COLLECTED',amount_collected=?,collection_reference=?,collected_by=?,collected_at=CURRENT_TIMESTAMP,updated_at=CURRENT_TIMESTAMP,legacy_unverified=false WHERE order_id=?",amount,reference.trim(),actor,id);
        event(id,"COD_COLLECTED",amount,"VND");return readCod(id);
    }
    @Transactional
    public Checkout checkout(OrderContextClient.Context order,UUID key){
        sepay.requireMethod(order.method());register(order);
        if(!SePayGateway.online(order.method()))throw new ConflictException("Đơn không dùng SePay");
        var replay=jdbc.queryForList("SELECT * FROM payment.attempts WHERE order_id=? AND request_key=?",order.orderId(),key);
        if(!replay.isEmpty())return checkout(replay.getFirst());
        if(!order.status().equals("PENDING")||!order.inventoryState().equals("RESERVED")||order.expiresAt()==null||!order.expiresAt().isAfter(Instant.now()))throw new ConflictException("Đơn chưa giữ hàng hoặc đã hết hạn thanh toán");
        if(Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM payment.attempts WHERE order_id=? AND status IN('SUCCEEDED','REFUNDED'))",Boolean.class,order.orderId())))throw new ConflictException("Đơn đã có giao dịch thành công");
        jdbc.update("UPDATE payment.attempts SET status='EXPIRED',updated_at=CURRENT_TIMESTAMP WHERE order_id=? AND status='PENDING' AND expires_at<=CURRENT_TIMESTAMP",order.orderId());
        var active=jdbc.queryForList("SELECT * FROM payment.attempts WHERE order_id=? AND status='PENDING'",order.orderId());
        if(!active.isEmpty())return checkout(active.getFirst());
        UUID id=UUID.randomUUID();String invoice="pay_"+id.toString().replace("-","");
        byte[] random=new byte[32];new java.security.SecureRandom().nextBytes(random);String token=HexFormat.of().formatHex(random);
        // Validate amount and form before committing an attempt.
        var environment=SePayGateway.environmentFor(order.method());
        sepay.fields(invoice,order.amount(),environment);
        jdbc.update("INSERT INTO payment.attempts(id,order_id,request_key,invoice,checkout_token,amount,status,expires_at,environment) VALUES(?,?,?,?,?,?,'PENDING',?,?)",id,order.orderId(),key,invoice,token,order.amount(),timestamp(order.expiresAt()),environment.name());
        return checkout(jdbc.queryForMap("SELECT * FROM payment.attempts WHERE id=?",id));
    }
    private Checkout checkout(Map<String,Object> row){
        Instant expires=((Timestamp)row.get("expires_at")).toInstant();
        if(!row.get("status").equals("PENDING")||!expires.isAfter(Instant.now()))throw new ConflictException("Lượt thanh toán đã kết thúc; kiểm tra trạng thái đơn");
        return new Checkout(row.get("id").toString(),row.get("invoice").toString(),sepay.checkoutUrl(row.get("checkout_token").toString()),expires);
    }
    public SePayGateway.Environment checkoutEnvironment(String token){
        if(!token.matches("[a-f0-9]{64}"))throw new NotFoundException("Không tìm thấy checkout");
        var rows=jdbc.queryForList("SELECT * FROM payment.attempts WHERE checkout_token=?",token);if(rows.isEmpty())throw new NotFoundException("Không tìm thấy checkout");checkout(rows.getFirst());return SePayGateway.Environment.valueOf(rows.getFirst().get("environment").toString());
    }
    public Map<String,String> checkoutForm(String token){
        if(!token.matches("[a-f0-9]{64}"))throw new NotFoundException("Không tìm thấy checkout");
        var rows=jdbc.queryForList("SELECT * FROM payment.attempts WHERE checkout_token=?",token);
        if(rows.isEmpty())throw new NotFoundException("Không tìm thấy checkout");
        var saved=rows.getFirst();checkout(saved);
        return sepay.fields(saved.get("invoice").toString(),(BigDecimal)saved.get("amount"),SePayGateway.Environment.valueOf(saved.get("environment").toString()));
    }
    @Transactional
    public Map<String,Object> reviewRefund(String id,String reason){
        var context=context(id,null);register(context);
        var paid=jdbc.queryForList("SELECT * FROM payment.attempts WHERE order_id=? AND status IN('SUCCEEDED','REFUNDED') ORDER BY created_at FOR UPDATE",id);
        if(paid.isEmpty())throw new ConflictException("Đơn chưa có giao dịch online đã thu tiền");
        var attempt=paid.getFirst();
        if(attempt.get("status").equals("REFUNDED"))return jdbc.queryForMap("SELECT * FROM payment.refunds WHERE attempt_id=?",attempt.get("id"));
        jdbc.update("INSERT INTO payment.refunds(id,order_id,attempt_id,amount,reason,status) VALUES(?,?,?,?,?,'REVIEW_REQUIRED') ON CONFLICT(attempt_id) DO NOTHING",UUID.randomUUID(),id,attempt.get("id"),attempt.get("amount"),reason);
        return jdbc.queryForMap("SELECT * FROM payment.refunds WHERE attempt_id=?",attempt.get("id"));
    }
    public void event(String id,String type,BigDecimal amount,String currency){
        UUID event=UUID.randomUUID();
        var payload=Map.of("eventId",event.toString(),"orderId",id,"type",type,"amount",amount,"currency",currency);
        jdbc.update("INSERT INTO payment.outbox(id,order_id,event_type,payload) VALUES(?,?,?,?::jsonb)",event,id,type,json.writeValueAsString(payload));
    }
    private static Timestamp timestamp(Instant value){return value==null?null:Timestamp.from(value);}
    public record CodPayment(String orderId,BigDecimal amountDue,BigDecimal amountCollected,String currency,String status,String collectionReference,String collectedBy,Instant collectedAt,boolean legacyUnverified){}
    public record Checkout(String attemptId,String invoice,String checkoutUrl,Instant expiresAt){}
}
