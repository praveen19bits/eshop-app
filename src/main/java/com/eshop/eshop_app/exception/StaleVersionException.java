package com.eshop.eshop_app.exception;

/** Thrown when {@code If-Match} does not name the current version; mapped to {@code 412}. */
public class StaleVersionException extends RuntimeException {

	public StaleVersionException(String message) {
		super(message);
	}

}
