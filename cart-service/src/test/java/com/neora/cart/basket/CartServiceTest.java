package com.neora.cart.basket;

import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.UnaryOperator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

class CartServiceTest {
    @Test void consumptionKeepsLineModifiedAfterOrderSnapshot() {
        CartRepository carts=mock(CartRepository.class);
        CartService service=new CartService(carts,RestClient.builder(),"http://catalog");
        var changed=new CartItem("item","product","M","Black",1).withQuantity(2);
        AtomicReference<Cart> state=new AtomicReference<>(new Cart("user",List.of(changed)));
        when(carts.mutate(eq("user"),any())).thenAnswer(call -> {
            UnaryOperator<Cart> mutation=call.getArgument(1); return state.updateAndGet(mutation);
        });
        service.consumeSnapshot("user",List.of(new CartService.PurchasedItem("item",0)));
        service.consumeItems("user",List.of("item"));
        assertEquals(List.of(changed),state.get().items());
        service.consumeSnapshot("user",List.of(new CartService.PurchasedItem("item",1)));
        assertEquals(List.of(),state.get().items());
    }

    @Test void historicalRedisCartWithoutRevisionStillLoads() {
        var cart=new tools.jackson.databind.ObjectMapper().readValue("""
                {"userId":"user","items":[{"id":"item","productId":"product","selectedSize":"M","selectedColor":"Black","quantity":1}]}
                """,Cart.class);
        assertEquals(0L,cart.items().getFirst().revision());
        assertEquals(1L,cart.items().getFirst().withQuantity(2).revision());
    }
    @Test
    void consumesOnlyPurchasedIdsAndIsIdempotent() {
        CartRepository carts = mock(CartRepository.class);
        CartService service = new CartService(carts, RestClient.builder(), "http://catalog");
        Cart original = new Cart("user-1", List.of(
                new CartItem("ordered", "product-1", "M", "Đen", 1),
                new CartItem("new", "product-2", "S", "Trắng", 1)));
        AtomicReference<Cart> state = new AtomicReference<>(original);
        when(carts.mutate(eq("user-1"), any())).thenAnswer(invocation -> {
            UnaryOperator<Cart> mutation = invocation.getArgument(1);
            return state.updateAndGet(mutation);
        });

        service.consumeItems("user-1", List.of("ordered"));
        service.consumeItems("user-1", List.of("ordered"));

        assertEquals(new Cart("user-1", List.of(original.items().get(1))), state.get());
        verify(carts, times(2)).mutate(eq("user-1"), any());
    }

    @Test
    void clearUsesSameAtomicMutationPath() {
        CartRepository carts = mock(CartRepository.class);
        CartService service = new CartService(carts, RestClient.builder(), "http://catalog");
        Cart original = new Cart("user-1", List.of(new CartItem("item", "product-1", "M", "Đen", 1)));
        AtomicReference<Cart> state = new AtomicReference<>(original);
        when(carts.mutate(eq("user-1"), any())).thenAnswer(invocation -> {
            UnaryOperator<Cart> mutation = invocation.getArgument(1);
            return state.updateAndGet(mutation);
        });

        service.clear("user-1");

        assertEquals(Cart.empty("user-1"), state.get());
        verify(carts).mutate(eq("user-1"), any());
    }
}
