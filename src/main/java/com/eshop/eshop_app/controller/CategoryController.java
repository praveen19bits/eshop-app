package com.eshop.eshop_app.controller;

import com.eshop.eshop_app.config.WebConfig;
import com.eshop.eshop_app.dto.CategoryListResponse;
import com.eshop.eshop_app.service.CategoryService;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** REST API for the categories of the shop's menu. Read-only. */
@RestController
@RequestMapping(path = "/api/categories", version = "1.0+")
public class CategoryController {

	private final CategoryService categoryService;

	public CategoryController(CategoryService categoryService) {
		this.categoryService = categoryService;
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

}
