package com.neora.inventory.config;

import org.springframework.context.annotation.*;
import org.springframework.web.client.RestClient;
import com.neora.shared.http.InternalHttp;

@Configuration
public class InventoryClients {
    @Bean RestClient.Builder restClientBuilder(){return InternalHttp.builder();}
}
