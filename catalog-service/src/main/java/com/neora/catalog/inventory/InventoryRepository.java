package com.neora.catalog.inventory;
import com.neora.catalog.integration.InventoryClient;




import org.springframework.stereotype.Repository;
import java.util.*;

@Repository

public class InventoryRepository {
    private final InventoryClient client;
    public InventoryRepository(InventoryClient client){this.client=client;}
    public List<Map<String,Object>> variants(String id){return client.variants(id);}
    public List<Movement> history(String id,int page,int size){return Arrays.asList(client.get("/internal/inventory/products/"+id+"/movements?page="+page+"&size="+size,Movement[].class));}
    public Optional<InventoryVariant> findById(String id){try{return Optional.ofNullable(client.get("/internal/inventory/variants/"+id,InventoryVariant.class));}catch(org.springframework.web.client.HttpClientErrorException.NotFound missing){return Optional.empty();}}
    public Optional<String> findIdByVariant(String id,String size,String color){return variants(id).stream().filter(v->size.equals(v.get("size"))&&color.equals(v.get("color"))).map(v->v.get("id").toString()).findFirst();}
    public boolean isActive(String id){return Boolean.TRUE.equals(client.get("/internal/inventory/variants/"+id+"/active",Boolean.class));}
    public void setActive(String id,boolean active){client.post("/internal/inventory/variants/"+id+"/active",Map.of("active",active),Void.class);}
    public void seed(InventoryVariant stock){client.post("/internal/inventory/variants",stock,Void.class);}
    public int adjust(String id,int delta,String operation,String actor,String reason){return adjust(id,delta,operation,actor,reason,"default");}
    public int adjust(String id,int delta,String operation,String actor,String reason,String warehouse){return client.post("/internal/inventory/variants/"+id+"/adjust",Map.of("delta",delta,"operation",operation,"actor",actor,"reason",reason,"warehouseId",warehouse==null?"default":warehouse),Integer.class);}
    public record Movement(String id,String variantId,String orderId,String operationKey,String kind,int quantity,
                           int deltaAvailable,int availableAfter,String actorType,String actorId,String reason,java.time.Instant occurredAt) {}
}
