package com.eshop.eshop_app.model;

import io.hypersistence.tsid.TSID;
import jakarta.persistence.Embeddable;

/** Category identifier: a time-sorted TSID in its 13-character string form. */
@Embeddable
public record CategoryId(String value) {

	public CategoryId {
		if (value == null || value.isBlank()) {
			throw new IllegalArgumentException("Category id must not be blank");
		}
	}

	public static CategoryId generate() {
		return new CategoryId(TSID.Factory.getTsid().toString());
	}

}
