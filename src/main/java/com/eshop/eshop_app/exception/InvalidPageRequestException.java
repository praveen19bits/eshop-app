package com.eshop.eshop_app.exception;

/** Thrown for unsupported paging or sorting parameters; mapped to {@code 400}. */
public class InvalidPageRequestException extends RuntimeException {

	public InvalidPageRequestException(String message) {
		super(message);
	}

}
