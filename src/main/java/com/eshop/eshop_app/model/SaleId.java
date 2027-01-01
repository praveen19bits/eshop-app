package com.eshop.eshop_app.model;

import io.hypersistence.tsid.TSID;
import jakarta.persistence.Embeddable;

/** Sale identifier: a time-sorted TSID in its 13-character string form. */
@Embeddable
public record SaleId(String value) {

	public SaleId {
		if (value == null || value.isBlank()) {
			throw new IllegalArgumentException("Sale id must not be blank");
		}
	}

	public static SaleId generate() {
		return new SaleId(TSID.Factory.getTsid().toString());
	}

}
