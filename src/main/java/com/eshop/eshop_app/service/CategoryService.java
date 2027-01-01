package com.eshop.eshop_app.service;

import java.util.List;

import com.eshop.eshop_app.config.CacheConfig;
import com.eshop.eshop_app.dto.CategoryResponse;
import com.eshop.eshop_app.entity.CategoryEntity;
import com.eshop.eshop_app.repository.CategoryRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Manages the categories of the shop's menu. */
@Service
public class CategoryService {

	private static final Logger log = LoggerFactory.getLogger(CategoryService.class);

	private final CategoryRepository categoryRepository;

	public CategoryService(CategoryRepository categoryRepository) {
		this.categoryRepository = categoryRepository;
	}

	/**
	 * Returns all categories by name. Only the first call asks the database; later calls get the
	 * remembered answer until it expires, so a new category can show up late. An empty menu is not
	 * remembered, so the first categories show up at once.
	 */
	@Cacheable(cacheNames = CacheConfig.CATEGORIES, unless = "#result.isEmpty()")
	@Transactional(readOnly = true)
	public List<CategoryResponse> findCategories() {
		return this.categoryRepository.findAllByOrderByName()
			.stream()
			.map((category) -> new CategoryResponse(category.getId().value(), category.getName()))
			.toList();
	}

	/**
	 * Adds a category unless one with this name exists.
	 * @return whether it was added
	 */
	@Transactional
	public boolean addCategoryIfMissing(String name) {
		// Two calls at the same moment can both pass this check. The unique constraint then
		// rejects the second one.
		if (this.categoryRepository.existsByName(name.strip())) {
			return false;
		}
		CategoryEntity category = this.categoryRepository.save(CategoryEntity.create(name));
		log.info("Category created: id={}", category.getId().value());
		return true;
	}

}
