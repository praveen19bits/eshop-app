package com.eshop.eshop_app.controller.ui;

import java.math.BigDecimal;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

/**
 * @param version the version of the product shown to the user, so that a change somebody
 * else made in the meantime is not overwritten
 */
record PriceForm(@NotNull @PositiveOrZero @Digits(integer = 10, fraction = 2) BigDecimal price,
		@NotNull Long version) {
}
