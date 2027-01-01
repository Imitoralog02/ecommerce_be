package com.neora.order.config;
import com.neora.shared.security.*; import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.*; import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain; import tools.jackson.databind.ObjectMapper;
@Configuration @EnableConfigurationProperties(JwtProperties.class)
public class OrderSecurityConfig {
    @Bean BearerTokenFilter filter(JwtProperties p, ObjectMapper m){return new BearerTokenFilter(p,m);}
    @Bean SecurityFilterChain chain(HttpSecurity h,BearerTokenFilter f)throws Exception{return h.csrf(c->c.disable()).sessionManagement(s->s.sessionCreationPolicy(org.springframework.security.config.http.SessionCreationPolicy.STATELESS)).authorizeHttpRequests(a->a.requestMatchers("/actuator/health/**","/internal/orders/**").permitAll().anyRequest().authenticated()).addFilterBefore(f,org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter.class).build();}
}
