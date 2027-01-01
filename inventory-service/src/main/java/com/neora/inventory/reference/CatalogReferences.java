package com.neora.inventory.reference;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.client.RestClient;
import java.util.*;

/** Rebuildable read projection; never owns product prices/campaign definitions. */
@Service
public class CatalogReferences {
    private final RestClient catalog;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;
    private final String key;
    private final List<String> tables=List.of("products","product_sizes","product_colors","flash_sales","flash_sale_offers","settings");
    public CatalogReferences(RestClient.Builder builder,JdbcTemplate jdbc,PlatformTransactionManager manager,
            @Value("${services.catalog-url}") String url,@Value("${app.internal-api-key}") String key) {
        this.catalog=builder.clone().baseUrl(url).build();this.jdbc=jdbc;this.transaction=new TransactionTemplate(manager);this.key=key;
    }
    public void refresh() {
        // HTTP happens before acquiring local database locks.
        var snapshot=catalog.get().uri("/internal/catalog/inventory-reference").header("X-Internal-Api-Key",key)
                .retrieve().body(new ParameterizedTypeReference<Map<String,List<String>>>(){});
        if(snapshot==null || !snapshot.keySet().equals(new HashSet<>(tables)))throw new IllegalStateException("Incomplete Catalog reference snapshot");
        transaction.executeWithoutResult(status->{
            jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended('catalog-reference',0))",rs->null);
            // Deferred local SKU FKs protect dimensions already used by stock.
            jdbc.update("DELETE FROM catalog_ref.product_sizes");
            jdbc.update("DELETE FROM catalog_ref.product_colors");
            for(String table:tables) {
                var columns=jdbc.queryForList("SELECT column_name FROM information_schema.columns WHERE table_schema='catalog_ref' AND table_name=? ORDER BY ordinal_position",String.class,table);
                var keys=jdbc.queryForList("SELECT a.attname FROM pg_constraint k JOIN unnest(k.conkey) WITH ORDINALITY x(n,p) ON true JOIN pg_attribute a ON a.attrelid=k.conrelid AND a.attnum=x.n WHERE k.contype='p' AND k.conrelid=?::regclass ORDER BY x.p",String.class,"catalog_ref."+table);
                var updates=columns.stream().filter(c->!keys.contains(c)).map(c->quote(c)+"=EXCLUDED."+quote(c)).toList();
                String sql="INSERT INTO catalog_ref."+quote(table)+" SELECT * FROM jsonb_populate_record(NULL::catalog_ref."+quote(table)+",?::jsonb) ON CONFLICT ("+String.join(",",keys.stream().map(CatalogReferences::quote).toList())+") "+(updates.isEmpty()?"DO NOTHING":"DO UPDATE SET "+String.join(",",updates));
                for(String row:snapshot.get(table))jdbc.update(sql,row);
            }
        });
    }
    private static String quote(String identifier) { return "\""+identifier.replace("\"","\"\"")+"\""; }
}
