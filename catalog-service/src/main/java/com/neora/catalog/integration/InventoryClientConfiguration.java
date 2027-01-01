package com.neora.catalog.integration;

import org.springframework.context.annotation.*;
import org.springframework.web.client.RestClient;
import com.neora.shared.http.InternalHttp;

@Configuration
public class InventoryClientConfiguration {
    @Bean RestClient.Builder restClientBuilder(){return InternalHttp.builder();}
}
