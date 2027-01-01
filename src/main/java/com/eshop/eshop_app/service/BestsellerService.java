package com.eshop.eshop_app.service;

import com.eshop.eshop_app.config.CacheConfig;
import com.eshop.eshop_app.dto.BestsellerListResponse;
import com.eshop.eshop_app.dto.CategoryResponse;
import com.eshop.eshop_app.entity.CategoryEntity;
import com.eshop.eshop_app.exception.ResourceNotFoundException;
import com.eshop.eshop_app.model.CategoryId;
import com.eshop.eshop_app.repository.CategoryRepository;
import com.eshop.eshop_app.repository.SaleRepository;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Finds out which products sell best. */
@Service
public class BestsellerService {

	private static final Limit LENGTH = Limit.of(10);

	private final SaleRepository saleRepository;

	private final CategoryRepository categoryRepository;

	public BestsellerService(SaleRepository saleRepository, CategoryRepository categoryRepository) {
		this.saleRepository = saleRepository;
		this.categoryRepository = categoryRepository;
	}

	/**
	 * Returns the 10 most sold products of a category. New sales, renamed and deleted products
	 * show up only when the cache entry expires. An empty list is not remembered.
	 * @throws ResourceNotFoundException if the category does not exist
	 */
	@Cacheable(cacheNames = CacheConfig.BESTSELLERS, unless = "#result.data().isEmpty()")
	@Transactional(readOnly = true)
	public BestsellerListResponse findBestsellers(CategoryId categoryId) {
		CategoryEntity category = this.categoryRepository.findById(categoryId)
			.orElseThrow(() -> new ResourceNotFoundException("Category '" + categoryId.value() + "' not found"));
		return new BestsellerListResponse(new CategoryResponse(category.getId().value(), category.getName()),
				this.saleRepository.findBestsellers(categoryId, LENGTH));
	}

}
