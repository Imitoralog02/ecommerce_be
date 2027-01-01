package com.neora.catalog.flashsale;
import com.neora.catalog.integration.InventoryClient;




import org.springframework.stereotype.Repository;
import java.util.*;

@Repository

public class FlashSaleAllocationRepository {
    private final InventoryClient client;
    public FlashSaleAllocationRepository(InventoryClient client){this.client=client;}
    public Optional<FlashSaleAllocation> findById(String id){try{return Optional.ofNullable(client.get("/internal/inventory/allocations/"+id,FlashSaleAllocation.class));}catch(org.springframework.web.client.HttpClientErrorException.NotFound missing){return Optional.empty();}}
    public FlashSaleAllocation createIfAbsent(String id,String campaign,String product,int quota){return client.post("/internal/inventory/allocations",Map.of("id",id,"campaignId",campaign,"productId",product,"quota",quota),FlashSaleAllocation.class);}
}
