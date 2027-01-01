package com.neora.payment;

import com.neora.shared.security.AuthenticatedUser;
import com.neora.shared.admin.AdminOperations;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.math.BigDecimal;

@RestController
public class PaymentController {
    private final PaymentService payments;
    private final SePayGateway sepay;
    private final SePayNotifications notifications;
    private final JdbcTemplate jdbc;
    private final byte[] key;
    public PaymentController(PaymentService payments,SePayGateway sepay,SePayNotifications notifications,JdbcTemplate jdbc,@Value("${app.internal-api-key}") String key){this.payments=payments;this.sepay=sepay;this.notifications=notifications;this.jdbc=jdbc;this.key=key.getBytes(StandardCharsets.UTF_8);}
    private void auth(String supplied){if(supplied==null||!MessageDigest.isEqual(key,supplied.getBytes(StandardCharsets.UTF_8)))throw new ResponseStatusException(HttpStatus.FORBIDDEN);}
    @GetMapping("/api/v1/payments/methods")
    public Map<String,Object> methods(){return Map.of("cod",true,"sepay",sepay.available("SEPAY"),"sepaySandbox",sepay.available("SEPAY_SANDBOX"),"sepayEnvironment",sepay.activeEnvironment());}
    @GetMapping("/internal/payments/methods")
    public Map<String,Object> internalMethods(@RequestHeader("X-Internal-Api-Key") String key){auth(key);return methods();}
    @GetMapping("/internal/payments/orders/{id}/cod")
    public PaymentService.CodPayment cod(@PathVariable String id,@RequestHeader("X-Internal-Api-Key") String key){auth(key);return payments.cod(id);}
    @PostMapping("/internal/payments/orders/{id}/cod/collect")
    public PaymentService.CodPayment collect(@PathVariable String id,@RequestBody Collection input,@RequestHeader("X-Internal-Api-Key") String key){auth(key);return payments.collect(id,input.amount(),input.reference(),input.actor());}
    @PostMapping("/internal/payments/orders/{id}/refund-review")
    public Object refund(@PathVariable String id,@RequestBody Refund input,@RequestHeader("X-Internal-Api-Key") String key){auth(key);return payments.reviewRefund(id,input.reason());}
    @PostMapping("/api/v1/payments/orders/{id}/checkout")
    public PaymentService.Checkout checkout(@AuthenticationPrincipal AuthenticatedUser user,@PathVariable String id,@RequestHeader("Idempotency-Key") UUID key){return payments.checkout(payments.context(id,user),key);}
    @GetMapping("/api/v1/payments/orders/{id}")
    public Object status(@AuthenticationPrincipal AuthenticatedUser user,@PathVariable String id){payments.context(id,user);return status(id);}
    @GetMapping("/internal/payments/orders/{id}")
    public Object internalStatus(@PathVariable String id,@RequestHeader("X-Internal-Api-Key") String key){auth(key);return status(id);}
    private Object status(String id){
        return Map.of("orderId",id,"attempts",jdbc.queryForList("SELECT id,invoice,environment,amount,currency,status,expires_at,created_at,updated_at FROM payment.attempts WHERE order_id=? ORDER BY created_at",id),"refunds",jdbc.queryForList("SELECT id,amount,reason,status,provider_reference,created_at,updated_at FROM payment.refunds WHERE order_id=? ORDER BY created_at",id));
    }
    @PostMapping("/api/v1/payments/sepay/ipn")
    public Map<String,Boolean> ipn(@RequestHeader(value="X-Secret-Key",required=false) String secret,@RequestBody JsonNode payload){notifications.receive(secret,payload);return Map.of("success",true);}
    @GetMapping(value="/api/v1/payments/sepay/checkouts/{token}",produces=MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> form(@PathVariable String token){
        var environment=payments.checkoutEnvironment(token);
        var fields=payments.checkoutForm(token);
        String action=sepay.checkoutAction(environment);
        boolean sandbox=environment==SePayGateway.Environment.SANDBOX;
        StringBuilder html=new StringBuilder("<!doctype html><html lang=\"vi\"><meta charset=\"utf-8\"><title>Thanh toán SePay</title><body><form method=\"POST\" action=\""+action+"\">");
        fields.forEach((name,value)->html.append("<input type=\"hidden\" name=\"").append(escape(name)).append("\" value=\"").append(escape(value)).append("\">"));
        html.append(sandbox?"<p>Thanh toán thử nghiệm SePay, không dùng tiền thật.</p>":"<p>Thanh toán đơn hàng qua SePay.</p>");
        html.append("<button type=\"submit\">Tiếp tục thanh toán</button></form></body></html>");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header("Content-Security-Policy","default-src 'none'; form-action "+java.net.URI.create(action).getScheme()+"://"+java.net.URI.create(action).getHost()+"; frame-ancestors 'none'; base-uri 'none'").header("Referrer-Policy","no-referrer").body(html.toString());
    }
    @GetMapping("/api/v1/payments/sepay/return/{kind}")
    public Map<String,String> returned(@PathVariable String kind){return Map.of("message","Quay lại ứng dụng và kiểm tra trạng thái đơn. Kết quả được xác minh bởi backend.");}
    @GetMapping("/api/v1/admin/payments/refunds")
    public Object refunds(@AuthenticationPrincipal AuthenticatedUser user,@RequestParam(defaultValue="0") int page){AdminOperations.require(user);return jdbc.queryForList("SELECT * FROM payment.refunds ORDER BY created_at DESC,id LIMIT 100 OFFSET ?",(long)Math.max(0,page)*100);}
    private static String escape(String value){return value.replace("&","&amp;").replace("\"","&quot;").replace("<","&lt;").replace(">","&gt;");}
    public record Collection(BigDecimal amount,String reference,String actor){}
    public record Refund(String reason){}
}
