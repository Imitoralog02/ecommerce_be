package com.neora.customer.returns;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;
import java.util.UUID;

public record ReturnRequest(
        @NotBlank @Size(max=100) String orderId,
        @NotEmpty @Size(max=50) List<@NotNull @Valid Item> items,
        @NotNull Reason reason, @NotNull Solution solution,
        @NotNull @Size(max=2000) String note,
        @Size(max=5) List<@NotNull UUID> imageIds) {
    public enum Reason { SIZE, QUALITY, NOT_AS_DESCRIBED, CHANGE_OF_MIND, OTHER }
    public enum Solution { EXCHANGE, REFUND }
    public record Item(@NotBlank @Size(max=100) String productId,
                       @NotBlank @Size(max=30) String selectedSize,
                       @NotBlank @Size(max=100) String selectedColor,
                       @Min(1) @Max(100) int quantity,
                       @Size(max=30) String targetSize) {}
    public List<UUID> images() { return imageIds==null ? List.of() : imageIds; }
}
