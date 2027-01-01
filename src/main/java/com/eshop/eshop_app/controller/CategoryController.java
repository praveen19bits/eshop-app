package com.eshop.eshop_app.controller;

import com.eshop.eshop_app.config.WebConfig;
import com.eshop.eshop_app.dto.BestsellerListResponse;
import com.eshop.eshop_app.dto.CategoryListResponse;
import com.eshop.eshop_app.model.CategoryId;
import com.eshop.eshop_app.service.BestsellerService;
import com.eshop.eshop_app.service.CategoryService;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** REST API for the categories of the shop's menu and their bestsellers. Read-only. */
@RestController
@RequestMapping(path = "/api/categories", version = "1.0+")
public class CategoryController {

	private final CategoryService categoryService;

	private final BestsellerService bestsellerService;

	public CategoryController(CategoryService categoryService, BestsellerService bestsellerService) {
		this.categoryService = categoryService;
		this.bestsellerService = bestsellerService;
	}

	/**
	 * {@code GET /api/categories}: all categories by name. Responds {@code 200}, also when
	 * empty. Not paged, because a menu is short and always shown as a whole.
	 */
	@GetMapping
	ResponseEntity<CategoryListResponse> findCategories() {
		return ResponseEntity.ok()
			.cacheControl(CacheControl.noCache())
			.varyBy(WebConfig.API_VERSION_HEADER)
			.body(new CategoryListResponse(this.categoryService.findCategories()));
	}

	/**
	 * {@code GET /api/categories/{categoryId}/bestsellers}: the 10 most sold products, best
	 * first. Can be a few minutes old. Responds {@code 200}, also when nothing was sold, or
	 * {@code 404} if the category does not exist.
	 */
	@GetMapping("/{categoryId}/bestsellers")
	ResponseEntity<BestsellerListResponse> findBestsellers(@PathVariable CategoryId categoryId) {
		return ResponseEntity.ok()
			.cacheControl(CacheControl.noCache())
			.varyBy(WebConfig.API_VERSION_HEADER)
			.body(this.bestsellerService.findBestsellers(categoryId));
	}

}
