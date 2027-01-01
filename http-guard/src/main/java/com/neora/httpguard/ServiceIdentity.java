package com.neora.httpguard;

import java.util.List;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.util.ClassUtils;

/** The executable module determines its security role; renaming a deployment must not disable guards. */
final class ServiceIdentity {
    private static final List<String> MODULES = List.of("gateway", "auth", "catalog", "cart", "order", "notification", "customer", "inventory", "payment");
    private ServiceIdentity() {}
    static String resolve(ConfigurableEnvironment env) {
        String found = null;
        for (String module : MODULES) {
            String main = "com.neora." + module + "." + Character.toUpperCase(module.charAt(0)) + module.substring(1) + "Application";
            if (ClassUtils.isPresent(main, ClassUtils.getDefaultClassLoader())) {
                if (found != null) throw new IllegalStateException("Multiple service executables on the HTTP guard classpath");
                found = module + "-service";
            }
        }
        // Standalone library tests have no executable service on their classpath.
        return found != null ? found : env.getProperty("spring.application.name", "unknown-service");
    }
}
