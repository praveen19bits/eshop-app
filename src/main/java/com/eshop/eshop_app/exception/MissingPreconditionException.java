package com.eshop.eshop_app.exception;

/** Thrown when an update is sent without {@code If-Match}; mapped to {@code 428}. */
public class MissingPreconditionException extends RuntimeException {

	public MissingPreconditionException(String message) {
		super(message);
	}

}
