package com.neora.inventory.config;
import org.springframework.context.annotation.Bean; import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity; import org.springframework.security.web.SecurityFilterChain;
import com.neora.shared.security.*;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.config.http.SessionCreationPolicy;
import tools.jackson.databind.ObjectMapper;
@Configuration @EnableConfigurationProperties(JwtProperties.class) public class InventorySecurityConfig {
    @Bean BearerTokenFilter filter(JwtProperties properties,ObjectMapper mapper) { return new BearerTokenFilter(properties,mapper); }
    @Bean SecurityFilterChain chain(HttpSecurity http,BearerTokenFilter filter) throws Exception {
        return http.csrf(csrf -> csrf.disable()).sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth.requestMatchers("/api/v1/admin/**").hasRole("ADMIN").anyRequest().permitAll())
                .addFilterBefore(filter,UsernamePasswordAuthenticationFilter.class).build();
    }
}
