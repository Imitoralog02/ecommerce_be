package com.neora.customer;

import com.neora.customer.address.AddressRequest;
import com.neora.customer.address.ShippingAddressRepository;
import com.neora.customer.address.AddressService;
import com.neora.customer.wishlist.WishlistItem;
import com.neora.customer.wishlist.WishlistRepository;
import com.neora.shared.error.ConflictException;
import com.neora.shared.testing.PostgresTestDatabase;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.dao.DuplicateKeyException;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "BUSINESS_TEST_DB_URL", matches = ".+")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PostgresCustomerIntegrationTest {
    private PostgresTestDatabase database;
    private AddressService addresses;
    private ShippingAddressRepository repository;
    private WishlistRepository wishlists;

    @BeforeAll void connect() {
        database = new PostgresTestDatabase("customer");
        database.context().register(ShippingAddressRepository.class, WishlistRepository.class, AddressService.class);
        database.context().refresh();
        addresses = database.context().getBean(AddressService.class);
        repository = database.context().getBean(ShippingAddressRepository.class);
        wishlists = database.context().getBean(WishlistRepository.class);
    }

    @AfterAll void cleanup() { if (database != null) database.close(); }

    @Test void concurrentFirstAddressesHaveExactlyOneDefault() throws Exception {
        String user = UUID.randomUUID().toString();
        PostgresTestDatabase.concurrently(IntStream.range(0, 8).mapToObj(i -> (Callable<String>) () ->
                addresses.create(user, request(false)).id()).toList());
        assertThat(addresses.list(user)).hasSize(8).filteredOn(item -> item.isDefault()).hasSize(1);
    }

    @Test void concurrentAddressRequestsCannotExceedLimit() throws Exception {
        String user = UUID.randomUUID().toString();
        for (int i = 0; i < 9; i++) addresses.create(user, request(false));
        var results = PostgresTestDatabase.concurrently(IntStream.range(0, 6).mapToObj(i -> (Callable<Boolean>) () -> {
            try { addresses.create(user, request(false)); return true; }
            catch (ConflictException expected) { return false; }
        }).toList());
        assertThat(results).filteredOn(Boolean.TRUE::equals).hasSize(1);
        assertThat(addresses.list(user)).hasSize(10);
    }

    @Test void changingAndDeletingDefaultKeepsAnotherAddressDefault() {
        String user = UUID.randomUUID().toString();
        var first = addresses.create(user, request(false));
        var second = addresses.create(user, request(false));
        addresses.setDefault(user, second.id());
        assertThat(addresses.list(user)).filteredOn(item -> item.isDefault()).extracting(item -> item.id()).containsExactly(second.id());
        addresses.delete(user, second.id());
        assertThat(addresses.list(user)).singleElement().satisfies(item -> {
            assertThat(item.id()).isEqualTo(first.id());
            assertThat(item.isDefault()).isTrue();
        });
    }

    @Test void uniqueDefaultIndexRejectsDirectSqlAndOwnershipIsEnforced() {
        String user = UUID.randomUUID().toString();
        addresses.create(user, request(false));
        var second = addresses.create(user, request(false));
        assertThatThrownBy(() -> database.jdbc().update("UPDATE address.shipping_addresses SET is_default = TRUE WHERE id = ?", second.id()))
                .isInstanceOf(DuplicateKeyException.class);
        assertThat(repository.findByIdAndUserId(second.id(), "another-user")).isEmpty();
    }

    @Test void concurrentWishlistAddsAreIdempotent() throws Exception {
        String user = UUID.randomUUID().toString();
        Instant added = Instant.now();
        PostgresTestDatabase.concurrently(IntStream.range(0, 8).mapToObj(i -> (Callable<Integer>) () ->
                wishlists.add(user, new WishlistItem("product", added), 100).items().size()).toList());
        assertThat(wishlists.findById(user).orElseThrow().items()).hasSize(1);
    }

    @Test void wishlistLimitAndUserIsolationAreAtomic() throws Exception {
        String user = UUID.randomUUID().toString();
        for (int i = 0; i < 99; i++) wishlists.add(user, new WishlistItem("product-" + i, Instant.now()), 100);
        var results = PostgresTestDatabase.concurrently(IntStream.range(0, 6).mapToObj(i -> (Callable<Boolean>) () -> {
            try { wishlists.add(user, new WishlistItem("new-" + i, Instant.now()), 100); return true; }
            catch (ConflictException expected) { return false; }
        }).toList());
        assertThat(results).filteredOn(Boolean.TRUE::equals).hasSize(1);
        wishlists.remove("another-user", "product-1");
        assertThat(wishlists.findById(user).orElseThrow().items()).hasSize(100);
        wishlists.deleteById(user);
        assertThat(wishlists.findById(user).orElseThrow().items()).isEmpty();
    }

    private AddressRequest request(boolean makeDefault) {
        return new AddressRequest("Customer", "0908123456", "Street", "Ward", "District", "City", makeDefault, "Home");
    }
}
