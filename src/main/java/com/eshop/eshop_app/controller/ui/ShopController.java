package com.eshop.eshop_app.controller.ui;

import java.util.List;

import com.eshop.eshop_app.dto.CategoryResponse;
import com.eshop.eshop_app.model.CategoryId;
import com.eshop.eshop_app.model.ProductId;
import com.eshop.eshop_app.service.BestsellerService;
import com.eshop.eshop_app.service.CategoryService;
import com.eshop.eshop_app.service.ProductService;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

/** Pages of the shopper. They only read. */
@Controller
@RequestMapping("/shop")
class ShopController {

	private static final int PAGE_SIZE = 12;

	private final ProductService productService;

	private final CategoryService categoryService;

	private final BestsellerService bestsellerService;

	ShopController(ProductService productService, CategoryService categoryService,
			BestsellerService bestsellerService) {
		this.productService = productService;
		this.categoryService = categoryService;
		this.bestsellerService = bestsellerService;
	}

	/** The category menu. Spring calls this before every page of this controller. */
	@ModelAttribute("categories")
	List<CategoryResponse> categories() {
		return this.categoryService.findCategories();
	}

	/** One page of products, or the products with exactly this name. */
	@GetMapping
	String products(@RequestParam(defaultValue = "") String name, @RequestParam(defaultValue = "0") int page,
			Model model) {
		PageRequest pageable = PageRequest.of(Math.max(page, 0), PAGE_SIZE);
		model.addAttribute("name", name.strip());
		model.addAttribute("products", name.isBlank() ? this.productService.findProducts(pageable)
				: this.productService.findProductsByName(name, pageable));
		return "shop/products";
	}

	@GetMapping("/products/{productId}")
	String product(@PathVariable ProductId productId, Model model) {
		model.addAttribute("product", this.productService.getProduct(productId));
		return "shop/product";
	}

	@GetMapping("/categories/{categoryId}")
	String bestsellers(@PathVariable CategoryId categoryId, Model model) {
		model.addAttribute("bestsellers", this.bestsellerService.findBestsellers(categoryId));
		return "shop/bestsellers";
	}

}
