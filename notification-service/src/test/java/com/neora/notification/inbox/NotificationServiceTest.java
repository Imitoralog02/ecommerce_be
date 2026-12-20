package com.neora.notification.inbox;

import com.neora.events.OrderEvent;
import com.neora.events.OrderEventType;
import com.neora.shared.error.NotFoundException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class NotificationServiceTest {
    @Mock NotificationRepository repository;

    @Test
    void replayedKafkaEventDoesNotOverwriteReadState() {
        NotificationService service = new NotificationService(repository);
        OrderEvent event = new OrderEvent("ORDER_CREATED:ord_123", OrderEventType.ORDER_CREATED,
                "ord_123", "user-1", "PENDING", BigDecimal.valueOf(489000), Instant.now());
        when(repository.insert(any(Notification.class))).thenThrow(new DuplicateKeyException("already handled"));

        service.createFrom(event);

        ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
        verify(repository).insert(captor.capture());
        assertThat(captor.getValue().id()).isEqualTo(event.eventId());
        assertThat(captor.getValue().title()).isEqualTo("Đã nhận đơn hàng");
        assertThat(captor.getValue().message()).doesNotContain("PENDING", "ord_123");
        verify(repository, never()).markRead(anyString(), anyString());
    }

    @Test
    void markingReadUsesOneUserScopedUpdate() {
        Notification notification = new Notification("event", "user-1", "ORDER_CREATED", "Title", "Message", "order", true, Instant.now());
        when(repository.markRead("event", "user-1")).thenReturn(Optional.of(notification));
        assertThat(new NotificationService(repository).markRead("user-1", "event").read()).isTrue();
    }

    @Test
    void missingOrAnotherUsersNotificationIsNotFound() {
        assertThatThrownBy(() -> new NotificationService(repository).markRead("other-user", "event"))
                .isInstanceOf(NotFoundException.class);
        verify(repository).markRead("event", "other-user");
    }
}
