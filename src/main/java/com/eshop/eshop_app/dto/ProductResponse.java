package com.eshop.eshop_app.dto;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * @param version increases on every update; also sent as the {@code ETag}
 */
public record ProductResponse(String id, String sku, String name, String description, BigDecimal price, long version,
		Instant createdAt, Instant updatedAt) {
}
