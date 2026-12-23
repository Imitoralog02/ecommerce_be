package com.neora.customer.review;

import jakarta.validation.constraints.*;
import java.util.List;
import java.util.UUID;

public record ReviewRequest(
        @NotBlank @Size(max=100) String orderId,
        @NotBlank @Size(max=40) String selectedSize,
        @NotBlank @Size(max=100) String selectedColor,
        @Min(1) @Max(5) int rating,
        @NotBlank @Size(min=10,max=2000) String comment,
        @NotNull Fit fit,
        @Min(80) @Max(250) Integer heightCm,
        @Min(20) @Max(300) Integer weightKg,
        @Size(max=5) List<@NotNull UUID> imageIds,
        boolean publishImages
) {
    public enum Fit { SMALL, TRUE_TO_SIZE, LARGE }
    public List<UUID> images() { return imageIds==null ? List.of() : List.copyOf(imageIds); }
}
