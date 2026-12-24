package com.neora.order.fulfillment;

import com.neora.order.ordering.*;
import com.neora.shared.security.AuthenticatedUser;
import com.neora.shared.testing.PostgresTestDatabase;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.security.access.AccessDeniedException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="BUSINESS_TEST_DB_URL", matches=".+")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PostgresAdminSearchTest {
    PostgresTestDatabase db;
    AdminOrderController controller;
    final AuthenticatedUser admin = new AuthenticatedUser("admin", "admin@example.test", "ADMIN");

    @BeforeAll void start() {
        db = new PostgresTestDatabase("ordersearch");
        db.context().register(OrderRepository.class, AdminOrderController.class);
        db.context().refresh();
        controller = db.context().getBean(AdminOrderController.class);
    }
    @AfterAll void close() { if (db != null) db.close(); }

    String order(String name, String phone, String tracking, String status, Instant time) {
        String id = UUID.randomUUID().toString();
        db.jdbc().update("""
                INSERT INTO ordering.orders(id,user_id,status,inventory_state,subtotal,shipping_fee,discount,total,
                    payment_type,recipient_name,phone,tracking_number,created_at,updated_at)
                VALUES (?, 'search-user', ?, 'PENDING', 0, 0, 0, 0, 'COD', ?, ?, ?, ?, ?)
                """, id, status, name, phone, tracking, Timestamp.from(time), Timestamp.from(time));
        return id;
    }
    @Test void searchesBeforePaginationAndCountsAllMatchingStatuses() {
        String prefix = "Đặng Ánh " + UUID.randomUUID();
        Instant now = Instant.parse("2026-12-20T00:00:00Z");
        for (int i = 0; i < 25; i++) order(prefix, "0901234567", "SHIP-" + i, "PENDING", now.plusSeconds(i));
        String old = order(prefix, "0901234567", "OLD-TRACK", "SHIPPED", now.minusSeconds(1));
        order(prefix, "0901234567", "hidden", "ABANDONED", now.plusSeconds(100));
        var page = controller.list(admin, 1, 20, prefix.replace("Đặng Ánh", "dang anh"), null);
        assertThat(page.totalElements()).isEqualTo(26);
        assertThat(page.totalPages()).isEqualTo(2);
        assertThat(page.content()).hasSize(6).extracting(row -> row.order().id()).contains(old);
        assertThat(page.summary().needsAction()).isEqualTo(25);
        assertThat(page.summary().shipped()).isEqualTo(1);
        assertThat(page.searchScope()).isEqualTo("ALL");
        var shipped = controller.list(admin, 0, 20, prefix, OrderStatus.SHIPPED);
        assertThat(shipped.totalElements()).isEqualTo(1);
        assertThat(shipped.content()).singleElement().satisfies(row -> assertThat(row.order().id()).isEqualTo(old));
        assertThat(shipped.summary().needsAction()).isZero();
        assertThat(controller.list(admin, 0, 20, old, null).content()).hasSize(1);
        assertThat(controller.list(admin, 0, 20, "OLD-TRACK", null).content()).hasSize(1);
    }
    @Test void literalWildcardsPhoneAndEmptyOutOfRangePages() {
        String marker = "Literal%_!" + UUID.randomUUID();
        order(marker, "0987654000", "literal", "PENDING", Instant.now());
        assertThat(controller.list(admin, 0, 20, marker, null).totalElements()).isEqualTo(1);
        assertThat(controller.list(admin, 0, 20, "0987654000", null).totalElements()).isEqualTo(1);
        var empty = controller.list(admin, 999, 20, marker, null);
        assertThat(empty.content()).isEmpty();
        assertThat(empty.totalElements()).isEqualTo(1);
        assertThat(controller.list(admin, 0, 20, UUID.randomUUID().toString(), null).totalElements()).isZero();
        assertThatThrownBy(() -> controller.list(admin, 0, 20, "a".repeat(201), null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> controller.list(new AuthenticatedUser("buyer", "b@example.test", "CUSTOMER"), 0, 20, "", null)).isInstanceOf(AccessDeniedException.class);
    }
}
