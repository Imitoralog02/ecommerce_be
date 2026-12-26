package com.neora.httpguard;

import java.util.List;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;

@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class HttpGuardConfiguration {
    @Bean HttpGuardPolicy httpGuardPolicy(ConfigurableEnvironment environment) { return HttpGuardPolicy.from(environment); }
    @Bean @ConditionalOnMissingBean(AttemptLimiter.class)
    AttemptLimiter authAttemptLimiter(StringRedisTemplate redis) { return new RedisAttemptLimiter(redis); }

    @Bean FilterRegistrationBean<CorsFilter> httpCors(HttpGuardPolicy policy) {
        CorsConfiguration cors = new CorsConfiguration();
        cors.setAllowedOrigins(policy.origins());
        cors.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        cors.setAllowedHeaders(List.of("Authorization", "Content-Type", "Idempotency-Key"));
        cors.setExposedHeaders(List.of("Content-Type", "Retry-After"));
        cors.setAllowCredentials(false);
        cors.setMaxAge(600L);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", cors);
        return registration(new CorsFilter(source), Ordered.HIGHEST_PRECEDENCE + 10);
    }
    @Bean FilterRegistrationBean<RequestSizeFilter> httpRequestSize(HttpGuardPolicy policy) {
        return registration(new RequestSizeFilter(policy), Ordered.HIGHEST_PRECEDENCE + 20);
    }
    @Bean FilterRegistrationBean<AuthRateLimitFilter> httpAuthRateLimit(HttpGuardPolicy policy, AttemptLimiter limiter) {
        return registration(new AuthRateLimitFilter(policy, limiter), Ordered.HIGHEST_PRECEDENCE + 30);
    }
    private static <T extends jakarta.servlet.Filter> FilterRegistrationBean<T> registration(T filter, int order) {
        FilterRegistrationBean<T> registration = new FilterRegistrationBean<>(filter);
        registration.setOrder(order);
        return registration;
    }
}
