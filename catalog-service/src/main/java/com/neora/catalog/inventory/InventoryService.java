package com.neora.catalog.inventory;
import com.neora.catalog.integration.InventoryClient;
import org.springframework.stereotype.Service;
import java.util.*;import java.nio.charset.StandardCharsets;import java.security.*;
/** Compatibility API; Inventory is the only stock transaction owner. */
@Service public class InventoryService {
 private final InventoryClient client;
 public InventoryService(InventoryClient client){this.client=client;}
 public Availability availability(String id,String size,String color){return client.availability(id,size,color);}
 public void reserve(String id,List<Line> lines){client.post("/internal/inventory/reservations/"+id,Map.of("lines",lines),Void.class);}
 public void release(String id,List<Line> lines){client.post("/internal/inventory/reservations/"+id+"/release",Map.of("lines",lines),Void.class);}
 public void finalizeReservation(String id,List<Line> lines){client.post("/internal/inventory/reservations/"+id+"/finalize",Map.of("lines",lines),Void.class);}
    public static String variantId(String productId, String size, String color) {
        try {
            byte[] data = (productId + "\u0000" + size + "\u0000" + color).getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 không khả dụng", ex);
        }
    }

    public record Line(String productId, String size, String color, int quantity,
                       String flashSaleId, java.math.BigDecimal unitPrice) {
        public Line(String productId, String size, String color, int quantity) {
            this(productId, size, color, quantity, null, null);
        }
    }
    public record Availability(String productId, String size, String color, int available) {}
}
