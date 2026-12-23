package com.neora.customer.media;

import java.time.Instant;

public record MediaImageInfo(String id, MediaPurpose purpose, String contentType,
                             int sizeBytes, int width, int height, Instant createdAt) {}
