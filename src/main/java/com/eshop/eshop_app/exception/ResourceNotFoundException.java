package com.eshop.eshop_app.exception;

/** Thrown when a requested resource does not exist; mapped to {@code 404}. */
public class ResourceNotFoundException extends RuntimeException {

	public ResourceNotFoundException(String message) {
		super(message);
	}

}
