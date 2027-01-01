package com.neora.inventory.admin;

import com.neora.shared.admin.CreationRequests;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.ObjectMapper;

@Configuration
public class AdminCreationConfiguration {
    @Bean
    CreationRequests creationRequests(JdbcTemplate jdbc, ObjectMapper json) {
        return new CreationRequests(jdbc, json);
    }
}
