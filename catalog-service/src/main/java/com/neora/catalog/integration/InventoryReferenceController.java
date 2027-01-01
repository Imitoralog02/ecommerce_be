package com.neora.catalog.integration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

/** Internal read model feed. Catalog remains the only writer of these definitions. */
@RestController
public class InventoryReferenceController {
    private final JdbcTemplate jdbc;
    private final byte[] key;
    public InventoryReferenceController(JdbcTemplate jdbc,@Value("${app.internal-api-key}") String key) {
        this.jdbc=jdbc;this.key=key.getBytes(StandardCharsets.UTF_8);
    }
    @GetMapping("/internal/catalog/inventory-reference")
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Map<String,List<String>> snapshot(@RequestHeader(value="X-Internal-Api-Key",required=false) String supplied) {
        if(supplied==null || !MessageDigest.isEqual(key,supplied.getBytes(StandardCharsets.UTF_8)))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        Map<String,List<String>> result=new LinkedHashMap<>();
        for(String name:List.of("product.products","product.product_sizes","product.product_colors","flash_sale.flash_sales","flash_sale.flash_sale_offers")) {
            result.put(name.substring(name.indexOf('.')+1),jdbc.query("SELECT to_jsonb(t)::text FROM "+name+" t",(rs,row)->rs.getString(1)));
        }
        result.put("settings",jdbc.query("SELECT to_jsonb(t)::text FROM (SELECT id,low_stock_threshold FROM storefront.settings) t",(rs,row)->rs.getString(1)));
        return result;
    }
}
