package com.eshop.eshop_app.controller.ui;

import java.math.BigDecimal;

import com.eshop.eshop_app.dto.ProductResponse;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

/**
 * The form to add or edit a product, with the same limits as the API.
 * @param version the version shown to the user, so that a change somebody else made in the
 * meantime is not overwritten; {@code null} for a new product
 */
record ProductForm(
		@NotBlank(message = "Enter a SKU.") @Size(max = 64, message = "Use at most 64 characters.") String sku,
		@NotBlank(message = "Enter a name.") @Size(max = 200, message = "Use at most 200 characters.") String name,
		@Size(max = 2000, message = "Use at most 2000 characters.") String description,
		@NotNull @PositiveOrZero @Digits(integer = 10, fraction = 2) BigDecimal price, Long version) {

	static ProductForm empty() {
		return new ProductForm(null, null, null, null, null);
	}

	static ProductForm of(ProductResponse product) {
		return new ProductForm(product.sku(), product.name(), product.description(), product.price(),
				product.version());
	}

	/** An empty text field arrives as an empty string, but means that there is no description. */
	String descriptionOrNull() {
		return (this.description == null || this.description.isBlank()) ? null : this.description.strip();
	}

}
