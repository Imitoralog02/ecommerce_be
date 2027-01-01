package com.neora.inventory.reference;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record Product(
        String id,
        String pieceNumber,
        String title,
        String brand,
        String subCategory,
        String category,
        BigDecimal price,
        BigDecimal originalPrice,
        String composition,
        String description,
        List<String> availableSizes,
        List<String> availableColors,
        List<String> colorNames,
        String imageType,
        String imagePath,
        String tag,
        boolean heroPiece,
        double rating,
        int reviewCount,
        int soldCount,
        boolean active,
        Instant createdAt,
        Instant updatedAt
) {}
