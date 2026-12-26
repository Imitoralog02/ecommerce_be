package com.neora.httpguard;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.annotation.Configuration;
import static org.assertj.core.api.Assertions.*;

class ProductionStartupTest {
    @Configuration(proxyBeanMethods=false) static class Empty {}
    private SpringApplication application() {
        var app=new SpringApplication(Empty.class);
        app.setWebApplicationType(WebApplicationType.NONE);app.setBannerMode(Banner.Mode.OFF);app.setLogStartupInfo(false);
        return app;
    }
    @Test void springFactoriesInvokesGuardBeforeCreatingAnyBeans() {
        assertThatThrownBy(()->application().run("--spring.profiles.active=production","--spring.application.name=gateway-service",
                "--spring.data.redis.password=", "--spring.main.log-startup-info=false"))
                .hasMessageContaining("spring.data.redis.password");
    }
    @Test void productionStartsWithExplicitSecretsAndOriginWithoutDevelopmentEnv() {
        try(var context=application().run("--spring.profiles.active=production","--spring.application.name=gateway-service",
                "--spring.data.redis.password=qa-Redis-6P3jW7nQ0sT4vZ8c", "--app.http.allowed-origins=https://admin.shop.invalid")) {
            assertThat(context.isActive()).isTrue();
            assertThat(context.getEnvironment().getProperty("server.forward-headers-strategy")).isEqualTo("none");
        }
    }
}
