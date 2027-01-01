package com.eshop.eshop_app.service;

import java.time.Instant;
import java.util.List;

import com.eshop.eshop_app.entity.SaleEntity;
import com.eshop.eshop_app.repository.ProductRepository;
import com.eshop.eshop_app.repository.SaleRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Creates the sales of the example in LNP/caching/00-start-here.md, because we have no checkout. */
@Service
public class ExampleSalesService {

	private final ProductRepository productRepository;

	private final SaleRepository saleRepository;

	public ExampleSalesService(ProductRepository productRepository, SaleRepository saleRepository) {
		this.productRepository = productRepository;
		this.saleRepository = saleRepository;
	}

	/** Puts a product into a category, unless it has one or one of the two doesn't exist. */
	@Transactional
	public void assignCategoryIfMissing(String sku, String categoryName) {
		this.productRepository.assignCategoryIfMissing(sku, categoryName);
	}

	/**
	 * Records one sale per quantity, unless the product has sales already or doesn't exist.
	 * @return the number of new sales
	 */
	@Transactional
	public int addSalesIfMissing(String sku, List<Integer> quantities) {
		return this.productRepository.findBySku(sku)
			.filter((product) -> !this.saleRepository.existsByProduct(product))
			.map((product) -> this.saleRepository
				.saveAll(quantities.stream().map((quantity) -> SaleEntity.create(product, quantity, Instant.now())).toList())
				.size())
			.orElse(0);
	}

}
