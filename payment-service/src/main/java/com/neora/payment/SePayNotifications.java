package com.neora.payment;

import com.neora.shared.error.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.util.*;

@Service
public class SePayNotifications {
    private final JdbcTemplate jdbc;
    private final PaymentService payments;
    private final SePayGateway sepay;
    public SePayNotifications(JdbcTemplate jdbc,PaymentService payments,SePayGateway sepay){this.jdbc=jdbc;this.payments=payments;this.sepay=sepay;}
    @Transactional
    public void receive(String secret,JsonNode payload){accept(payload,sepay.verifyIpn(secret));}
    @Transactional
    public void accept(JsonNode payload,SePayGateway.Environment environment){
        String type=text(payload,"notification_type");
        if(!List.of("ORDER_PAID","TRANSACTION_VOID").contains(type))throw new IllegalArgumentException("Unsupported payment notification");
        var order=payload.path("order");var transaction=payload.path("transaction");
        String invoice=text(order,"order_invoice_number"),providerOrder=text(order,"id"),providerTransaction=text(transaction,"id");
        BigDecimal amount=amount(order,"order_amount");
        if(amount.compareTo(amount(transaction,"transaction_amount"))!=0||!text(order,"order_currency").equals("VND")||!text(transaction,"transaction_currency").equals("VND"))throw new ConflictException("Payment amount/currency does not match");
        if(!text(transaction,"transaction_status").equals("APPROVED"))throw new ConflictException("Transaction is not approved");
        if(type.equals("ORDER_PAID")&&(!text(order,"order_status").equals("CAPTURED")||!text(transaction,"transaction_type").equals("PAYMENT")))throw new ConflictException("Payment is not captured");
        if(type.equals("TRANSACTION_VOID")&&!text(transaction,"transaction_type").equals("VOID"))throw new ConflictException("Transaction is not voided");
        var found=jdbc.queryForList("SELECT * FROM payment.attempts WHERE invoice=?",invoice);
        if(found.isEmpty())throw new NotFoundException("Unknown payment invoice");
        // All mutating paths lock context before attempt, including checkout/expiry.
        jdbc.queryForMap("SELECT order_id FROM payment.order_context WHERE order_id=? FOR UPDATE",found.getFirst().get("order_id"));
        found=jdbc.queryForList("SELECT * FROM payment.attempts WHERE invoice=? FOR UPDATE",invoice);
        var attempt=found.getFirst();
        if(!environment.name().equals(attempt.get("environment")))throw new ConflictException("IPN environment does not match attempt");
        Object id=attempt.get("id");String orderId=attempt.get("order_id").toString();
        if(amount.compareTo((BigDecimal)attempt.get("amount"))!=0)throw new ConflictException("Payment amount does not match order");
        if(attempt.get("provider_order_id")!=null&&!providerOrder.equals(attempt.get("provider_order_id")))throw new ConflictException("Provider order identity changed");
        String eventKey=type+":"+providerTransaction;
        var prior=jdbc.queryForList("SELECT attempt_id,amount,currency FROM payment.webhook_receipts WHERE environment=? AND event_key=?",environment.name(),eventKey);
        if(!prior.isEmpty()){
            var receipt=prior.getFirst();
            if(!id.equals(receipt.get("attempt_id"))||amount.compareTo((BigDecimal)receipt.get("amount"))!=0)throw new ConflictException("Provider transaction reused");
            return;
        }
        jdbc.update("INSERT INTO payment.webhook_receipts(event_key,attempt_id,notification_type,provider_transaction_id,amount,currency,environment) VALUES(?,?,?,?,?,'VND',?)",eventKey,id,type,providerTransaction,amount,environment.name());
        if(type.equals("ORDER_PAID")){
            if("REFUNDED".equals(attempt.get("status")))return; // Late paid notification must not undo a verified reversal.
            if("SUCCEEDED".equals(attempt.get("status"))){if(!providerTransaction.equals(attempt.get("provider_transaction_id")))throw new ConflictException("Attempt already captured by another transaction");return;}
            jdbc.update("UPDATE payment.attempts SET status='SUCCEEDED',provider_order_id=?,provider_transaction_id=?,updated_at=CURRENT_TIMESTAMP WHERE id=?",providerOrder,providerTransaction,id);
            var context=jdbc.queryForMap("SELECT * FROM payment.order_context WHERE order_id=? FOR UPDATE",orderId);
            boolean expired=context.get("expires_at")!=null&&!((java.sql.Timestamp)context.get("expires_at")).toInstant().isAfter(java.time.Instant.now());
            boolean duplicate=jdbc.queryForObject("SELECT count(*) FROM payment.attempts WHERE order_id=? AND status='SUCCEEDED'",Long.class,orderId)>1;
            if(expired||duplicate||"CANCELLED".equals(context.get("order_status")))refund(attempt,expired?"PAYMENT_AFTER_DEADLINE":duplicate?"DUPLICATE_PAYMENT":"ORDER_CANCELLED");
            payments.event(orderId,"PAYMENT_SUCCEEDED",amount,"VND");
        }else{
            if(!List.of("SUCCEEDED","REFUNDED").contains(attempt.get("status")))throw new ConflictException("Cannot reverse an unconfirmed charge");
            jdbc.update("UPDATE payment.attempts SET status='REFUNDED',updated_at=CURRENT_TIMESTAMP WHERE id=?",id);
            jdbc.update("INSERT INTO payment.refunds(id,order_id,attempt_id,amount,reason,status,provider_reference) VALUES(?,?,?,?,?,'REFUNDED',?) ON CONFLICT(attempt_id) DO UPDATE SET status='REFUNDED',provider_reference=EXCLUDED.provider_reference,updated_at=CURRENT_TIMESTAMP",UUID.randomUUID(),orderId,id,amount,"PROVIDER_VOID",providerTransaction);
            payments.event(orderId,"PAYMENT_REFUNDED",amount,"VND");
        }
    }
    private void refund(Map<String,Object> attempt,String reason){jdbc.update("INSERT INTO payment.refunds(id,order_id,attempt_id,amount,reason,status) VALUES(?,?,?,?,?,'REVIEW_REQUIRED') ON CONFLICT(attempt_id) DO NOTHING",UUID.randomUUID(),attempt.get("order_id"),attempt.get("id"),attempt.get("amount"),reason);}
    private static String text(JsonNode node,String name){String value=node.path(name).asString("");if(value.isBlank()||value.length()>200)throw new IllegalArgumentException("Missing/invalid "+name);return value;}
    private static BigDecimal amount(JsonNode node,String name){try{return new BigDecimal(text(node,name));}catch(NumberFormatException ex){throw new IllegalArgumentException("Invalid payment amount");}}
}
