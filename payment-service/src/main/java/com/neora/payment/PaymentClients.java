package com.neora.payment;

import org.springframework.context.annotation.*;
import org.springframework.web.client.RestClient;
import com.neora.shared.http.InternalHttp;

@Configuration
public class PaymentClients {
    @Bean RestClient.Builder restClientBuilder(){return InternalHttp.builder();}
}
