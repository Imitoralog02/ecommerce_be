package com.neora.customer.address;

import com.neora.shared.error.ConflictException;
import com.neora.shared.error.NotFoundException;
import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AddressServiceTest {
    private final ShippingAddressRepository repository = mock(ShippingAddressRepository.class);
    private final AddressService service = new AddressService(repository);

    @Test void firstAddressBecomesDefaultEvenWhenRequestDoesNotAskForIt() {
        when(repository.insert(any())).thenAnswer(call -> call.getArgument(0));
        var response = service.create("user-1", request(false));
        assertThat(response.isDefault()).isTrue();
        assertThat(response.recipientName()).isEqualTo("Nguyễn An");
        var sequence = inOrder(repository);
        sequence.verify(repository).lockUser("user-1");
        sequence.verify(repository).countByUserId("user-1");
        sequence.verify(repository).clearDefault("user-1");
        sequence.verify(repository).insert(any());
    }

    @Test void settingDefaultClearsPreviousDefaultForSameUser() {
        when(repository.findByIdAndUserId("new", "user-1")).thenReturn(Optional.of(address("new", false)));
        when(repository.save(any())).thenAnswer(call -> call.getArgument(0));
        assertThat(service.setDefault("user-1", "new").isDefault()).isTrue();
        verify(repository).lockUser("user-1");
        verify(repository).clearDefault("user-1");
    }

    @Test void laterAddressKeepsExistingDefault() {
        when(repository.countByUserId("user-1")).thenReturn(1L);
        when(repository.insert(any())).thenAnswer(call -> call.getArgument(0));
        assertThat(service.create("user-1", request(false)).isDefault()).isFalse();
        verify(repository, never()).clearDefault(anyString());
    }

    @Test void addressLimitIsCheckedAfterLockingUser() {
        when(repository.countByUserId("user-1")).thenReturn(10L);
        assertThatThrownBy(() -> service.create("user-1", request(false))).isInstanceOf(ConflictException.class);
        verify(repository).lockUser("user-1");
        verify(repository, never()).insert(any());
    }

    @Test void editingDetailsWithoutRequestingDefaultPreservesCurrentDefaultFlag() {
        when(repository.findByIdAndUserId("old", "user-1")).thenReturn(Optional.of(address("old", true)));
        when(repository.save(any())).thenAnswer(call -> call.getArgument(0));
        assertThat(service.update("user-1", "old", request(false)).isDefault()).isTrue();
        verify(repository, never()).clearDefault(anyString());
    }

    @Test void deletingDefaultPromotesAnotherAddressWithoutReinsertingIt() {
        when(repository.findByIdAndUserId("old", "user-1")).thenReturn(Optional.of(address("old", true)));
        when(repository.findByUserIdOrderByCreatedAtDesc("user-1")).thenReturn(List.of(address("next", false)));
        service.delete("user-1", "old");
        verify(repository).deleteByIdAndUserId("old", "user-1");
        verify(repository).save(argThat(value -> value.id().equals("next") && value.isDefault()));
        verify(repository, never()).insert(any());
    }

    @Test void anotherUsersAddressCannotBeChanged() {
        assertThatThrownBy(() -> service.setDefault("other-user", "old")).isInstanceOf(NotFoundException.class);
        verify(repository, never()).clearDefault(anyString());
    }

    private AddressRequest request(boolean makeDefault) {
        return new AddressRequest(" Nguyễn An ", " 0908123456 ", " 12 Nguyễn Huệ ", "Bến Nghé",
                "Quận 1", "TP. Hồ Chí Minh", makeDefault, "Nhà riêng");
    }
    private ShippingAddress address(String id, boolean makeDefault) {
        Instant now = Instant.parse("2026-10-15T00:00:00Z");
        return new ShippingAddress(id, "user-1", "Nguyễn An", "0908123456", "12 Nguyễn Huệ",
                "Bến Nghé", "Quận 1", "TP. Hồ Chí Minh", makeDefault, "Nhà riêng", now, now);
    }
}
