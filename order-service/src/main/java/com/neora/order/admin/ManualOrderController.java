package com.neora.order.admin;

import com.neora.order.ordering.*;
import com.neora.shared.admin.AdminOperations;
import com.neora.shared.security.AuthenticatedUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin/orders")
public class ManualOrderController {
    private final ManualOrderService service;

    public ManualOrderController(ManualOrderService service) { this.service=service; }

    public record Line(@NotBlank @Size(max=100) String productId,
                       @NotBlank @Size(max=40) String size,
                       @NotBlank @Size(max=100) String color,
                       @Min(1) @Max(99) int quantity) {}
    public record Draft(@NotBlank @Size(max=100) String customerId,
                        @NotBlank String shippingType,
                        @Size(max=32) String couponCode,
                        @NotEmpty @Size(max=50) List<@Valid @NotNull Line> lines) {}
    public record Create(@Valid @NotNull Draft draft,
                         @NotBlank @Size(max=100) String recipientName,
                         @NotBlank @Pattern(regexp="^[0-9+ .()-]{8,20}$") String phone,
                         @NotBlank @Size(max=300) String addressLine,
                         @NotBlank @Pattern(regexp="[a-f0-9]{64}") String quoteFingerprint,
                         @NotNull @Size(max=3000) String note) {}

    @PostMapping("/quote")
    public ManualOrderService.Quote quote(@AuthenticationPrincipal AuthenticatedUser actor,
                                          @RequestHeader("Authorization") String bearer,
                                          @Valid @RequestBody Draft draft) {
        AdminOperations.require(actor);
        return service.quote(bearer,draft);
    }

    @PostMapping
    @ResponseStatus(org.springframework.http.HttpStatus.CREATED)
    public OrderResponse create(@AuthenticationPrincipal AuthenticatedUser actor,
                                @RequestHeader("Authorization") String bearer,
                                @RequestHeader("Idempotency-Key") UUID key,
                                @Valid @RequestBody Create input) {
        AdminOperations.require(actor);
        return service.create(actor.id(),bearer,key,input);
    }

    @GetMapping("/{id}/origin")
    public Object origin(@AuthenticationPrincipal AuthenticatedUser actor,@PathVariable String id) {
        AdminOperations.require(actor);
        return service.origin(id);
    }
}
