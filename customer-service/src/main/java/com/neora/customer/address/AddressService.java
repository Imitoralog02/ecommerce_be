package com.neora.customer.address;

import com.neora.shared.error.ConflictException;
import com.neora.shared.error.NotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

@Service
public class AddressService {
    private static final int MAX_ADDRESSES = 10;
    private final ShippingAddressRepository addresses;

    public AddressService(ShippingAddressRepository addresses) { this.addresses = addresses; }

    public List<AddressResponse> list(String userId) {
        return addresses.findByUserIdOrderByCreatedAtDesc(userId).stream().map(AddressResponse::from).toList();
    }

    @Transactional
    public AddressResponse create(String userId, AddressRequest request) {
        addresses.lockUser(userId);
        long count = addresses.countByUserId(userId);
        if (count >= MAX_ADDRESSES) throw new ConflictException("Mỗi tài khoản chỉ được lưu tối đa 10 địa chỉ");
        boolean makeDefault = request.isDefault() || count == 0;
        if (makeDefault) addresses.clearDefault(userId);
        Instant now = Instant.now();
        return AddressResponse.from(addresses.insert(new ShippingAddress(null, userId,
                request.recipientName().trim(), request.phoneNumber().trim(), request.streetAddress().trim(),
                cleanNullable(request.ward()), cleanNullable(request.district()), request.city().trim(),
                makeDefault, request.label().trim(), now, now)));
    }

    @Transactional
    public AddressResponse update(String userId, String id, AddressRequest request) {
        addresses.lockUser(userId);
        ShippingAddress current = find(userId, id);
        if (request.isDefault()) addresses.clearDefault(userId);
        return AddressResponse.from(addresses.save(current.withDetails(request.recipientName().trim(),
                request.phoneNumber().trim(), request.streetAddress().trim(), cleanNullable(request.ward()),
                cleanNullable(request.district()), request.city().trim(), request.isDefault() || current.isDefault(),
                request.label().trim())));
    }

    @Transactional
    public void delete(String userId, String id) {
        addresses.lockUser(userId);
        ShippingAddress deleted = find(userId, id);
        addresses.deleteByIdAndUserId(id, userId);
        if (deleted.isDefault()) {
            addresses.findByUserIdOrderByCreatedAtDesc(userId).stream().findFirst()
                    .ifPresent(candidate -> addresses.save(candidate.withDefault(true)));
        }
    }

    @Transactional
    public AddressResponse setDefault(String userId, String id) {
        addresses.lockUser(userId);
        ShippingAddress current = find(userId, id);
        addresses.clearDefault(userId);
        return AddressResponse.from(addresses.save(current.withDefault(true)));
    }

    private ShippingAddress find(String userId, String id) {
        return addresses.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new NotFoundException("Không tìm thấy địa chỉ"));
    }

    private String cleanNullable(String value) { return value == null ? "" : value.trim(); }
}
