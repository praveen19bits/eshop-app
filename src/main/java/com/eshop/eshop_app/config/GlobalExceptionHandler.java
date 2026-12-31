package com.eshop.eshop_app.config;

import java.util.List;
import java.util.Map;

import com.eshop.eshop_app.exception.DuplicateSkuException;
import com.eshop.eshop_app.exception.InvalidPageRequestException;
import com.eshop.eshop_app.exception.MissingPreconditionException;
import com.eshop.eshop_app.exception.ResourceNotFoundException;
import com.eshop.eshop_app.exception.StaleVersionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Maps exceptions from all controllers to RFC 9457 {@link ProblemDetail} responses.
 * Clients should branch on the {@code code} property, which is stable, not on the text.
 * Standard Spring MVC exceptions are handled by the superclass and get a {@code code} that
 * depends on the status.
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

	private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

	@Override
	protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
			HttpHeaders headers, HttpStatusCode status, WebRequest request) {
		List<String> errors = ex.getAllErrors()
			.stream()
			.map(error -> error instanceof FieldError field ? field.getField() + ": " + field.getDefaultMessage()
					: error.getDefaultMessage())
			.sorted()
			.toList();
		return handleExceptionInternal(ex, validationProblem(errors), headers, status, request);
	}

	/** Handles constraints declared directly on controller parameters. */
	@Override
	protected ResponseEntity<Object> handleHandlerMethodValidationException(HandlerMethodValidationException ex,
			HttpHeaders headers, HttpStatusCode status, WebRequest request) {
		List<String> errors = ex.getParameterValidationResults()
			.stream()
			.flatMap(result -> result.getResolvableErrors()
				.stream()
				.map(error -> result.getMethodParameter().getParameterName() + ": " + error.getDefaultMessage()))
			.sorted()
			.toList();
		return handleExceptionInternal(ex, validationProblem(errors), headers, status, request);
	}

	/** Every response of the superclass passes through here. */
	@Override
	protected ResponseEntity<Object> createResponseEntity(Object body, HttpHeaders headers, HttpStatusCode status,
			WebRequest request) {
		if (body instanceof ProblemDetail problem) {
			Map<String, Object> properties = problem.getProperties();
			if (properties == null || !properties.containsKey("code")) {
				problem.setProperty("code", defaultCode(status));
			}
		}
		return super.createResponseEntity(body, headers, status, request);
	}

	@ExceptionHandler(InvalidPageRequestException.class)
	ProblemDetail handle(InvalidPageRequestException ex) {
		return problem(HttpStatus.BAD_REQUEST, "INVALID_PAGE_REQUEST", "Invalid Page Request", ex.getMessage());
	}

	@ExceptionHandler(ResourceNotFoundException.class)
	ProblemDetail handle(ResourceNotFoundException ex) {
		return problem(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "Resource Not Found", ex.getMessage());
	}

	@ExceptionHandler(DuplicateSkuException.class)
	ProblemDetail handle(DuplicateSkuException ex) {
		return problem(HttpStatus.CONFLICT, "DUPLICATE_SKU", "Duplicate SKU", ex.getMessage());
	}

	@ExceptionHandler(StaleVersionException.class)
	ProblemDetail handle(StaleVersionException ex) {
		return problem(HttpStatus.PRECONDITION_FAILED, "STALE_VERSION", "Precondition Failed", ex.getMessage());
	}

	@ExceptionHandler(MissingPreconditionException.class)
	ProblemDetail handle(MissingPreconditionException ex) {
		return problem(HttpStatus.PRECONDITION_REQUIRED, "PRECONDITION_REQUIRED", "Precondition Required",
				ex.getMessage());
	}

	@ExceptionHandler(OptimisticLockingFailureException.class)
	ProblemDetail handle(OptimisticLockingFailureException ex) {
		log.warn("Concurrent modification rejected", ex);
		return problem(HttpStatus.CONFLICT, "CONCURRENT_MODIFICATION", "Concurrent Modification",
				"The resource was modified by another request; reload it and try again");
	}

	@ExceptionHandler(Exception.class)
	ProblemDetail handleUnexpected(Exception ex) {
		log.error("Unexpected exception", ex);
		// The message may contain SQL or other internals, so it is logged but never returned.
		return problem(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "Internal Server Error",
				"An unexpected error occurred");
	}

	// Written out, not taken from HttpStatus: Spring renames those constants now and then.
	private static String defaultCode(HttpStatusCode status) {
		return switch (status.value()) {
			case 400 -> "BAD_REQUEST";
			case 404 -> "NOT_FOUND";
			case 405 -> "METHOD_NOT_ALLOWED";
			case 406 -> "NOT_ACCEPTABLE";
			case 413 -> "CONTENT_TOO_LARGE";
			case 415 -> "UNSUPPORTED_MEDIA_TYPE";
			case 500 -> "INTERNAL_ERROR";
			case 503 -> "SERVICE_UNAVAILABLE";
			default -> "HTTP_" + status.value();
		};
	}

	private static ProblemDetail validationProblem(List<String> errors) {
		ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Validation Error",
				"Request validation failed");
		problem.setProperty("errors", errors);
		return problem;
	}

	private static ProblemDetail problem(HttpStatus status, String code, String title, String detail) {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
		problem.setTitle(title);
		problem.setProperty("code", code);
		return problem;
	}

}
