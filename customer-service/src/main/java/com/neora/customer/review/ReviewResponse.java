package com.neora.customer.review;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public record ReviewResponse(String id, String buyerLabel, boolean verifiedPurchase,
        int rating, String comment, ReviewRequest.Fit fit, String purchasedSize,
        String purchasedColor, Integer heightCm, Integer weightKg, Instant createdAt,
        List<String> imageIds, int helpfulCount, boolean helpfulByMe, boolean mine, String shopReply) {
    public record Summary(long count, double averageRating, Map<Integer,Long> ratingCounts) {}
    public record Page(List<ReviewResponse> content, int page, int size, long totalElements,
                       int totalPages, Summary summary) {}
    public enum Filter { ALL, WITH_IMAGES, FIVE_STARS, MEASURED }
}
