package com.neora.inventory;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
@SpringBootApplication(scanBasePackages={"com.neora.inventory","com.neora.shared"})
public class InventoryApplication { public static void main(String[] args){SpringApplication.run(InventoryApplication.class,args);} }
