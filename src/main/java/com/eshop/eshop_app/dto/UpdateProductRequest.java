package com.eshop.eshop_app.dto;

import java.math.BigDecimal;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

public record UpdateProductRequest(
		@NotBlank @Size(max = 64) String sku,
		@NotBlank @Size(max = 200) String name,
		@Size(max = 2000) String description,
		@NotNull @PositiveOrZero @Digits(integer = 10, fraction = 2) BigDecimal price) {
}
