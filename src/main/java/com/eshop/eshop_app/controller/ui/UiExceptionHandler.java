package com.eshop.eshop_app.controller.ui;

import com.eshop.eshop_app.exception.ResourceNotFoundException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;

/**
 * Shows a page instead of JSON when a product of the UI does not exist. Runs before
 * {@code GlobalExceptionHandler}, which handles everything else and the whole API.
 */
@ControllerAdvice(basePackageClasses = UiExceptionHandler.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
class UiExceptionHandler {

	@ExceptionHandler(ResourceNotFoundException.class)
	@ResponseStatus(HttpStatus.NOT_FOUND)
	String notFound() {
		return "not-found";
	}

}
