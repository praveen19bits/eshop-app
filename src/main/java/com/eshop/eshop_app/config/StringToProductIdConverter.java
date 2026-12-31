package com.eshop.eshop_app.config;

import com.eshop.eshop_app.model.ProductId;
import org.springframework.core.convert.converter.Converter;
import org.springframework.stereotype.Component;

/** Binds path variables and request parameters to {@link ProductId}. */
@Component
public class StringToProductIdConverter implements Converter<String, ProductId> {

	@Override
	public ProductId convert(String source) {
		return ProductId.of(source);
	}

}
