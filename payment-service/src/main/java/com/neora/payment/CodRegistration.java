package com.neora.payment;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
@ConditionalOnProperty(name="app.workers.enabled",havingValue="true",matchIfMissing=true)
public class CodRegistration {
    private final PaymentService payments;
    private final ObjectMapper json;
    public CodRegistration(PaymentService payments,ObjectMapper json){this.payments=payments;this.json=json;}
    @KafkaListener(topics="${ORDER_TOPIC:order.lifecycle.v1}",groupId="${PAYMENT_ORDER_GROUP:payment-order-v1}")
    public void orderChanged(String body){
        String id=json.readTree(body).path("orderId").asString();
        try{var context=payments.context(id,null);if(!SePayGateway.online(context.method()))payments.cod(id);}
        catch(org.springframework.web.client.HttpClientErrorException.NotFound removed){/* Historical event for an explicitly removed order. */}
    }
}
