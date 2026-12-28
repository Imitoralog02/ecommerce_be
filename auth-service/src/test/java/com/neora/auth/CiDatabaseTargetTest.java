package com.neora.auth;

import com.neora.shared.testing.PostgresTestDatabase;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CiDatabaseTargetTest {
    @Test void acceptsOnlyDedicatedLoopbackTarget() {
        assertThatCode(() -> PostgresTestDatabase.requireCiTarget("jdbc:postgresql://127.0.0.1:49152/neora_ci_control", "neora_ci_test"))
                .doesNotThrowAnyException();
    }

    @Test void rejectsLiveDatabaseAndPortsBeforeAnyConnection() {
        for (String url : new String[]{"jdbc:postgresql://127.0.0.1:5433/ecommerce_auth",
                "jdbc:postgresql://127.0.0.1:5432/neora_ci_control", "jdbc:postgresql://127.0.0.1:49152/ecommerce_auth"}) {
            assertThatThrownBy(() -> PostgresTestDatabase.requireCiTarget(url, "neora_ci_test"))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test void rejectsRemoteCredentialsOptionsAndPrivilegedRole() {
        for (String url : new String[]{"jdbc:postgresql://db.example.test:49152/neora_ci_control",
                "jdbc:postgresql://127.0.0.1:49152/neora_ci_control?options=unsafe", "jdbc:postgresql://user:pass@127.0.0.1:49152/neora_ci_control"}) {
            assertThatThrownBy(() -> PostgresTestDatabase.requireCiTarget(url, "neora_ci_test"))
                    .isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> PostgresTestDatabase.requireCiTarget("jdbc:postgresql://127.0.0.1:49152/neora_ci_control", "ecommerce"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
