package com.neora.notification;

import com.neora.events.OrderEvent;
import com.neora.events.OrderEventType;
import com.neora.notification.inbox.Notification;
import com.neora.notification.inbox.NotificationRepository;
import com.neora.notification.inbox.NotificationService;
import com.neora.shared.error.NotFoundException;
import com.neora.shared.testing.PostgresTestDatabase;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@EnabledIfEnvironmentVariable(named = "BUSINESS_TEST_DB_URL", matches = ".+")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PostgresNotificationIntegrationTest {
    private PostgresTestDatabase database;
    private NotificationRepository repository;
    private NotificationService service;

    @BeforeAll void connect() {
        database = new PostgresTestDatabase("notification");
        database.context().register(NotificationRepository.class, NotificationService.class);
        database.context().refresh();
        repository = database.context().getBean(NotificationRepository.class);
        service = database.context().getBean(NotificationService.class);
    }
    @AfterAll void cleanup() { if (database != null) database.close(); }

    @Test void concurrentKafkaReplaysCreateExactlyOneNotificationAndKeepReadState() throws Exception {
        String user = UUID.randomUUID().toString();
        OrderEvent event = new OrderEvent("ORDER_CREATED:" + UUID.randomUUID(), OrderEventType.ORDER_CREATED,
                "order", user, "CONFIRMED", BigDecimal.TEN, Instant.now());
        PostgresTestDatabase.concurrently(IntStream.range(0, 8).mapToObj(i -> (Callable<Boolean>) () -> {
            service.createFrom(event);
            return true;
        }).toList());
        assertThat(service.list(user)).hasSize(1);
        service.markRead(user, event.eventId());
        service.createFrom(event);
        assertThat(service.list(user)).singleElement().satisfies(item -> {
            assertThat(item.id()).isEqualTo(event.eventId());
            assertThat(item.read()).isTrue();
            assertThat(item.title()).isEqualTo("Đơn hàng đã xác nhận");
            assertThat(item.referenceId()).isEqualTo(event.orderId());
        });
    }

    @Test void listingAndMarkingReadAreUserScopedAndMarkingIsIdempotent() {
        String user = UUID.randomUUID().toString();
        String id = UUID.randomUUID().toString();
        repository.insert(new Notification(id, user, "ORDER_CREATED", "Đơn hàng", "Thông báo", "order", false, Instant.now()));
        assertThat(service.list("another-user")).isEmpty();
        assertThatThrownBy(() -> service.markRead("another-user", id)).isInstanceOf(NotFoundException.class);
        assertThat(service.list(user).getFirst().read()).isFalse();
        assertThat(service.markRead(user, id).read()).isTrue();
        assertThat(service.markRead(user, id).read()).isTrue();
        assertThatThrownBy(() -> service.markRead(user, "missing")).isInstanceOf(NotFoundException.class);
    }

    @Test void listingUsesCreationTimeWithoutChangingMessagesOrReadFlags() {
        String user = UUID.randomUUID().toString();
        Instant old = Instant.parse("2026-12-01T00:00:00Z");
        repository.insert(new Notification("old-" + user, user, "ORDER_CREATED", "Cũ", "Đã đọc", "order", true, old));
        repository.insert(new Notification("new-" + user, user, "ORDER_SHIPPED", "Mới", "Đang giao", "order", false, old.plusSeconds(60)));
        List<Notification> saved = service.list(user);
        assertThat(saved).extracting(Notification::title).containsExactly("Mới", "Cũ");
        assertThat(saved).extracting(Notification::read).containsExactly(false, true);
    }
}
