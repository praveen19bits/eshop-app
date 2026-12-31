package com.eshop.eshop_app.model;

import java.math.BigDecimal;

/**
 * @param expectedVersion the version the client last read, or {@code null} to update
 * whatever version is current
 */
public record UpdateProductCmd(ProductId id, String sku, String name, String description, BigDecimal price,
		Long expectedVersion) {
}
