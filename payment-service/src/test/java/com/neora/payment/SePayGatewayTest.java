package com.neora.payment;

import org.junit.jupiter.api.Test;
import java.util.LinkedHashMap;
import java.math.BigDecimal;
import tools.jackson.databind.ObjectMapper;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SePayGatewayTest {
    private SePayGateway gateway(boolean enabled,String liveKey,String liveIpn){
        return new SePayGateway(enabled,"production","TEST","spsk_test_fixture","sandbox-ipn-fixture-32-characters-minimum",
                "LIVE",liveKey,liveIpn,"https://unit.example.invalid",new ObjectMapper());
    }
    @Test void productionUsesOnlyLiveCredentialsAndFixedProductionHosts(){
        var provider=gateway(true,"spsk_live_fixture","production-ipn-fixture-32-characters-minimum");
        assertThat(provider.available("SEPAY")).isTrue();assertThat(provider.available("SEPAY_SANDBOX")).isFalse();
        assertThat(provider.checkoutAction(SePayGateway.Environment.PRODUCTION)).isEqualTo("https://pay.sepay.vn/v1/checkout/init");
        assertThat(provider.apiBase(SePayGateway.Environment.PRODUCTION)).isEqualTo("https://pgapi.sepay.vn");
        assertThat(provider.fields("pay_fixture",BigDecimal.TEN,SePayGateway.Environment.PRODUCTION)).containsEntry("merchant","LIVE");
        assertThat(provider.fields("pay_fixture",BigDecimal.TEN,SePayGateway.Environment.SANDBOX)).containsEntry("merchant","TEST");
        assertThat(provider.verifyIpn("sandbox-ipn-fixture-32-characters-minimum")).isEqualTo(SePayGateway.Environment.SANDBOX);
        assertThat(provider.verifyIpn("production-ipn-fixture-32-characters-minimum")).isEqualTo(SePayGateway.Environment.PRODUCTION);
    }
    @Test void testKeyMissingKeysOrReusedIpnCannotEnableProduction(){
        assertThat(gateway(true,"spsk_test_fixture","production-ipn-fixture-32-characters-minimum").ready()).isFalse();
        assertThat(gateway(true,"","").ready()).isFalse();
        var methods=new PaymentController(null,gateway(true,"",""),null,null,"fixture-internal-key").methods();
        assertThat(methods).containsEntry("cod",true).containsEntry("sepay",false).containsEntry("sepaySandbox",false);
        assertThat(gateway(true,"spsk_live_fixture","sandbox-ipn-fixture-32-characters-minimum").ready()).isFalse();
        assertThatThrownBy(()->gateway(true,"","").requireMethod("SEPAY")).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
    }
    @Test void disablingNewCheckoutsStillAuthenticatesHistoricSandboxNotifications(){
        var provider=gateway(false,"spsk_live_fixture","production-ipn-fixture-32-characters-minimum");
        assertThat(provider.ready()).isFalse();
        assertThat(provider.verifyIpn("sandbox-ipn-fixture-32-characters-minimum")).isEqualTo(SePayGateway.Environment.SANDBOX);
    }
    @Test void signingUsesProtocolFieldOrderAndSkipsEmptyZeroAndUnsignedFields(){
        var fields=new LinkedHashMap<String,String>();
        // Deliberately shuffled; expected value independently generated with Node crypto.
        fields.put("success_url","https://example.invalid/success");fields.put("merchant","TEST");
        fields.put("order_invoice_number","INV_1");fields.put("order_amount","100000");
        fields.put("order_description","Test");fields.put("currency","VND");fields.put("operation","PURCHASE");
        fields.put("customer_id","0");fields.put("payment_method","");fields.put("lang","vi");fields.put("signature","ignored");
        assertThat(SePayGateway.sign(fields,"fixture-key")).isEqualTo("GWn8RMVvriiiJCnlkfgQ1b+dOmLnFClkFMdyNg46xl8=");
    }
}
