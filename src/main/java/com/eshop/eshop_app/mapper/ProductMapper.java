package com.eshop.eshop_app.mapper;

import com.eshop.eshop_app.dto.ProductResponse;
import com.eshop.eshop_app.entity.ProductEntity;
import org.springframework.stereotype.Component;

@Component
public class ProductMapper {

	public ProductResponse toResponse(ProductEntity product) {
		return new ProductResponse(product.getId().value(), product.getSku(), product.getName(),
				product.getDescription(), product.getPrice(), product.getVersion(), product.getCreatedAt(),
				product.getUpdatedAt());
	}

}
