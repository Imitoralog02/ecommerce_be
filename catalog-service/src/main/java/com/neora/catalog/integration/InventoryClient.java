package com.neora.catalog.integration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.*;
import org.springframework.http.*;
import java.util.*;

@Component

public class InventoryClient {
    private final RestClient client;
    private final String key;
    private final String baseUrl;
    public InventoryClient(RestClient.Builder builder,@Value("${services.inventory-url:http://localhost:8087}") String url,@Value("${app.internal-api-key}") String key){this.baseUrl=url.replaceAll("/$","");this.client=builder.clone().baseUrl(url).build();this.key=key;}
    public <T> T get(String path,Class<T> type){return client.get().uri(path).header("X-Internal-Api-Key",key).retrieve().body(type);}
    public com.neora.catalog.inventory.InventoryService.Availability availability(String id,String size,String color){
        return client.get().uri("/api/v1/products/{id}/availability?size={size}&color={color}",id,size,color)
                .header("X-Internal-Api-Key",key).retrieve().body(com.neora.catalog.inventory.InventoryService.Availability.class);
    }
    public <T> T post(String path,Object body,Class<T> type){return client.post().uri(path).header("X-Internal-Api-Key",key).body(body).retrieve().body(type);}
    public Map<String,Integer> adjustStock(String productId,Object body){
        var request=((ServletRequestAttributes)RequestContextHolder.currentRequestAttributes()).getRequest();
        return client.post().uri("/api/v1/admin/products/{id}/stock-adjustments",productId)
                .header("Authorization",request.getHeader("Authorization"))
                .header("Idempotency-Key",request.getHeader("Idempotency-Key"))
                .body(body).retrieve().body(new ParameterizedTypeReference<>(){});
    }
    public List<Map<String,Object>> variants(String id){return client.get().uri("/internal/inventory/products/{id}/variants",id).header("X-Internal-Api-Key",key).retrieve().body(new ParameterizedTypeReference<>(){});}
    public long active(String id){return variants(id).stream().filter(v->Boolean.TRUE.equals(v.get("active"))).count();}
    public long held(String id){return variants(id).stream().mapToLong(v->((Number)v.get("held")).longValue()).sum();}
    public Object forwardCurrentBody(){
        var result=forwardCurrent();
        if(!result.getStatusCode().is2xxSuccessful())throw new org.springframework.web.server.ResponseStatusException(result.getStatusCode(),"Inventory request failed");
        return new tools.jackson.databind.ObjectMapper().readValue(result.getBody(),Object.class);
    }
    public ResponseEntity<byte[]> forwardCurrent(){
        var request=((ServletRequestAttributes)RequestContextHolder.currentRequestAttributes()).getRequest();
        String query=request.getQueryString();
        var outbound=client.method(HttpMethod.valueOf(request.getMethod())).uri(java.net.URI.create(baseUrl+request.getRequestURI()+(query==null?"":"?"+query)));
        for(String name:List.of("Authorization","Idempotency-Key","Content-Type")){String value=request.getHeader(name);if(value!=null)outbound.header(name,value);}
        try{return outbound.body(request.getInputStream().readAllBytes()).exchange((sent,received)->ResponseEntity.status(received.getStatusCode()).contentType(received.getHeaders().getContentType()==null?MediaType.APPLICATION_JSON:received.getHeaders().getContentType()).body(received.getBody().readAllBytes()));}catch(java.io.IOException ex){throw new IllegalStateException("Cannot read request",ex);}
    }
}
