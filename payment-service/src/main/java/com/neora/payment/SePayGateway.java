package com.neora.payment;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.JsonNode;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.*;
import java.math.BigDecimal;

/** Fixed provider hosts and independent credentials for each payment environment. */
@Component
public class SePayGateway {
    public enum Environment { SANDBOX, PRODUCTION }
    public static final String CHECKOUT="https://pay-sandbox.sepay.vn/v1/checkout/init";
    private static final List<String> SIGNED=List.of("order_amount","merchant","currency","operation","order_description","order_invoice_number","customer_id","payment_method","success_url","error_url","cancel_url");
    private record Credentials(String merchant,String secret,String ipnSecret) {}
    private final boolean enabled;
    private final Environment active;
    private final Map<Environment,Credentials> credentials;
    private final String publicBase;
    private final ObjectMapper json;
    private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).followRedirects(HttpClient.Redirect.NEVER).build();
    @org.springframework.beans.factory.annotation.Autowired
    public SePayGateway(@Value("${app.sepay.enabled:false}") boolean enabled,
            @Value("${app.sepay.environment:sandbox}") String environment,
            @Value("${app.sepay.merchant-id:}") String sandboxMerchant,@Value("${app.sepay.secret-key:}") String sandboxSecret,
            @Value("${app.sepay.ipn-secret:}") String sandboxIpn,
            @Value("${app.sepay.production.merchant-id:}") String liveMerchant,@Value("${app.sepay.production.secret-key:}") String liveSecret,
            @Value("${app.sepay.production.ipn-secret:}") String liveIpn,@Value("${app.sepay.public-base-url:}") String publicBase,ObjectMapper json){
        this.enabled=enabled;this.active=Environment.valueOf(environment.trim().toUpperCase(Locale.ROOT));
        this.credentials=Map.of(Environment.SANDBOX,new Credentials(sandboxMerchant,sandboxSecret,sandboxIpn),Environment.PRODUCTION,new Credentials(liveMerchant,liveSecret,liveIpn));
        this.publicBase=publicBase.replaceAll("/$","");this.json=json;
    }
    // Existing isolated sandbox tests and integrations retain their constructor.
    public SePayGateway(boolean enabled,String merchant,String secret,String ipn,String publicBase,ObjectMapper json){this(enabled,"sandbox",merchant,secret,ipn,"","","",publicBase,json);}
    public static boolean online(String method){return "SEPAY".equals(method)||"SEPAY_SANDBOX".equals(method);}
    public static Environment environmentFor(String method){if(!online(method))throw new IllegalArgumentException("Unsupported online payment method");return "SEPAY".equals(method)?Environment.PRODUCTION:Environment.SANDBOX;}
    public boolean configured(Environment environment){
        var value=credentials.get(environment);String prefix=environment==Environment.PRODUCTION?"spsk_live_":"spsk_test_";
        if(value.merchant().isBlank()||!value.secret().startsWith(prefix)||value.ipnSecret().length()<32||value.ipnSecret().equals(value.secret()))return false;
        if(environment==Environment.PRODUCTION&&value.ipnSecret().equals(credentials.get(Environment.SANDBOX).ipnSecret()))return false;
        try{URI uri=URI.create(publicBase);return "https".equals(uri.getScheme())&&uri.getHost()!=null&&uri.getUserInfo()==null&&uri.getQuery()==null&&uri.getFragment()==null&&(uri.getPath().isEmpty()||uri.getPath().equals("/"))&&!Set.of("localhost","127.0.0.1","::1","[::1]").contains(uri.getHost());}catch(IllegalArgumentException ex){return false;}
    }
    public boolean ready(){return enabled&&configured(active);}
    public boolean available(String method){return online(method)&&ready()&&environmentFor(method)==active;}
    public String activeEnvironment(){return active.name().toLowerCase(Locale.ROOT);}
    public void requireMethod(String method){if(!available(method))throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Requested SePay environment is not configured or enabled");}
    public void requireReady(){if(!ready())throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"SePay is not configured");}
    private void requireConfigured(Environment environment){if(!configured(environment))throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Payment environment credentials unavailable");}
    public Environment verifyIpn(String supplied){
        Environment matched=null;
        for(var entry:credentials.entrySet())if(configured(entry.getKey())&&supplied!=null&&MessageDigest.isEqual(entry.getValue().ipnSecret().getBytes(StandardCharsets.UTF_8),supplied.getBytes(StandardCharsets.UTF_8))){if(matched!=null)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Ambiguous IPN credential");matched=entry.getKey();}
        if(matched==null)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Invalid IPN credential");return matched;
    }
    public String checkoutUrl(String token){return publicBase+"/api/v1/payments/sepay/checkouts/"+token;}
    public String checkoutAction(Environment environment){return environment==Environment.PRODUCTION?"https://pay.sepay.vn/v1/checkout/init":CHECKOUT;}
    public String apiBase(Environment environment){return environment==Environment.PRODUCTION?"https://pgapi.sepay.vn":"https://pgapi-sandbox.sepay.vn";}
    public Map<String,String> fields(String invoice,BigDecimal amount){return fields(invoice,amount,active);}
    public Map<String,String> fields(String invoice,BigDecimal amount,Environment environment){
        requireConfigured(environment);if(amount.signum()<=0)throw new IllegalArgumentException("Payment amount must be positive");
        final String value;try{value=amount.toBigIntegerExact().toString();}catch(ArithmeticException ex){throw new IllegalArgumentException("SePay VND amount must be a whole number");}
        Map<String,String> fields=new LinkedHashMap<>();fields.put("order_amount",value);fields.put("merchant",credentials.get(environment).merchant());fields.put("currency","VND");fields.put("operation","PURCHASE");
        fields.put("order_description","NEORA order "+invoice);fields.put("order_invoice_number",invoice);
        for(String kind:List.of("success","error","cancel"))fields.put(kind+"_url",publicBase+"/api/v1/payments/sepay/return/"+kind);
        fields.put("signature",sign(fields,credentials.get(environment).secret()));return Collections.unmodifiableMap(fields);
    }
    static String sign(Map<String,String> fields,String key){
        String canonical=String.join(",",SIGNED.stream().filter(k->fields.containsKey(k)&&!fields.get(k).isEmpty()&&!fields.get(k).equals("0")).map(k->k+"="+fields.get(k)).toList());
        try{Mac mac=Mac.getInstance("HmacSHA256");mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8),"HmacSHA256"));return Base64.getEncoder().encodeToString(mac.doFinal(canonical.getBytes(StandardCharsets.UTF_8)));}
        catch(java.security.GeneralSecurityException ex){throw new IllegalStateException("HMAC unavailable",ex);}
    }
    public JsonNode query(String invoice,Environment environment){
        requireConfigured(environment);if(!invoice.matches("pay_[a-f0-9]{32}"))throw new IllegalArgumentException("Invalid invoice");
        var value=credentials.get(environment);String auth=Base64.getEncoder().encodeToString((value.merchant()+":"+value.secret()).getBytes(StandardCharsets.UTF_8));
        var request=HttpRequest.newBuilder(URI.create(apiBase(environment)+"/v1/order/detail/"+invoice)).timeout(Duration.ofSeconds(8)).header("Authorization","Basic "+auth).GET().build();
        try{var response=http.send(request,HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));if(response.statusCode()==404)return null;if(response.statusCode()!=200)throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"SePay status lookup unavailable");return json.readTree(response.body()).path("data");}
        catch(java.io.IOException ex){throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"SePay status lookup unavailable");}catch(InterruptedException ex){Thread.currentThread().interrupt();throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"SePay lookup interrupted");}
    }
}
