package com.eshop.eshop_app.model;

import io.hypersistence.tsid.TSID;
import jakarta.persistence.Embeddable;

/** Product identifier: a time-sorted TSID in its 13-character string form. */
@Embeddable
public record ProductId(String value) {

	public ProductId {
		if (value == null || value.isBlank()) {
			throw new IllegalArgumentException("Product id must not be blank");
		}
	}

	public static ProductId of(String value) {
		return new ProductId(value);
	}

	public static ProductId generate() {
		return new ProductId(TSID.Factory.getTsid().toString());
	}

}
