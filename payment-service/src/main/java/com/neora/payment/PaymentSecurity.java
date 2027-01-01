package com.neora.payment;

import com.neora.shared.security.*;
import org.springframework.context.annotation.*;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import tools.jackson.databind.ObjectMapper;

@Configuration
@EnableConfigurationProperties(JwtProperties.class)
public class PaymentSecurity {
    @Bean BearerTokenFilter filter(JwtProperties properties,ObjectMapper mapper){return new BearerTokenFilter(properties,mapper);}
    @Bean SecurityFilterChain chain(HttpSecurity http,BearerTokenFilter filter)throws Exception{
        return http.csrf(c->c.disable()).sessionManagement(s->s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(a->a.requestMatchers("/actuator/health/**","/internal/**","/api/v1/payments/methods","/api/v1/payments/sepay/ipn","/api/v1/payments/sepay/checkouts/**","/api/v1/payments/sepay/return/**").permitAll().requestMatchers("/api/v1/admin/**").hasRole("ADMIN").anyRequest().authenticated())
                .addFilterBefore(filter,UsernamePasswordAuthenticationFilter.class).build();
    }
}
