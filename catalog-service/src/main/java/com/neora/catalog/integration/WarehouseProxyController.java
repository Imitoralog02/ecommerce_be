package com.neora.catalog.integration;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController

public class WarehouseProxyController {
    private final InventoryClient client;
    public WarehouseProxyController(InventoryClient client){this.client=client;}
    @RequestMapping({"/api/v1/admin/warehouses","/api/v1/admin/warehouses/**"})
    public ResponseEntity<byte[]> forward(){return client.forwardCurrent();}
}
