package com.neora.customer.returns;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record ReturnResponse(String id, String orderId, ReturnRequest.Reason reason,
        ReturnRequest.Solution solution, String note, Status status, BigDecimal maxRefundAmount,
        BigDecimal refundAmount, String resolutionReference, Instant createdAt, Instant updatedAt,
        List<Item> items, List<String> imageIds, List<Event> events) {
    public enum Status { SUBMITTED, APPROVED, RETURN_IN_TRANSIT, RECEIVED, EXCHANGE_SHIPPED, COMPLETED, REFUND_RECORDED, REJECTED, CANCELLED }
    public record Item(String productId, String title, String selectedSize, String selectedColor, int quantity, String targetSize) {}
    public record Event(int sequence, Status status, String note, Instant createdAt) {}
    public record Page(List<ReturnResponse> content, int page, int size, long totalElements, int totalPages) {}
    public record Option(String productId, String selectedSize, String selectedColor, int purchasedQuantity, int remainingQuantity) {}
    public record Eligibility(boolean eligible, String message, Instant deadline, List<Option> items) {}
}
