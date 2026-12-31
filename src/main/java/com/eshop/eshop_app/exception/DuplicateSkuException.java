package com.eshop.eshop_app.exception;

/** Thrown when another product already uses the SKU; mapped to {@code 409}. */
public class DuplicateSkuException extends RuntimeException {

	public DuplicateSkuException(String sku) {
		super("A product with SKU '" + sku + "' already exists");
	}

}
