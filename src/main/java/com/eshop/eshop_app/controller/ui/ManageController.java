package com.eshop.eshop_app.controller.ui;

import java.math.BigDecimal;
import java.util.List;

import com.eshop.eshop_app.dto.PagedResult;
import com.eshop.eshop_app.dto.ProductResponse;
import com.eshop.eshop_app.exception.DuplicateSkuException;
import com.eshop.eshop_app.exception.StaleVersionException;
import com.eshop.eshop_app.model.CreateProductCmd;
import com.eshop.eshop_app.model.ProductId;
import com.eshop.eshop_app.model.UpdateProductCmd;
import com.eshop.eshop_app.service.CategoryService;
import com.eshop.eshop_app.service.ExampleSalesService;
import com.eshop.eshop_app.service.ProductService;
import jakarta.validation.Valid;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * Pages of the catalog manager. Every successful write ends in a redirect, so a reload never
 * repeats it. The forms read the database, never the cache: an old version would be rejected.
 */
@Controller
@RequestMapping("/manage")
class ManageController {

	private static final int PAGE_SIZE = 10;

	private static final List<String> EXAMPLE_CATEGORIES = List.of("Home", "Electronics");

	/** The products of the example in LNP/caching/00-start-here.md. */
	private static final List<CreateProductCmd> EXAMPLES = List.of(
			new CreateProductCmd("EXAMPLE-P1", "Desk lamp", "A small lamp for your desk", new BigDecimal("24.99")),
			new CreateProductCmd("EXAMPLE-P2", "Wall clock", "A quiet clock for the wall", new BigDecimal("15.99")),
			new CreateProductCmd("EXAMPLE-P3", "Headphones", "Headphones with a cable", new BigDecimal("59.99")));

	/** SKU, category and sales of each example product. */
	private static final List<ExampleSales> EXAMPLE_SALES = List.of(
			new ExampleSales("EXAMPLE-P1", "Home", List.of(2, 3)), new ExampleSales("EXAMPLE-P2", "Home", List.of(1)),
			new ExampleSales("EXAMPLE-P3", "Electronics", List.of(4)));

	private final ProductService productService;

	private final CategoryService categoryService;

	private final ExampleSalesService exampleSalesService;

	ManageController(ProductService productService, CategoryService categoryService,
			ExampleSalesService exampleSalesService) {
		this.productService = productService;
		this.categoryService = categoryService;
		this.exampleSalesService = exampleSalesService;
	}

	/** One page of products, or the products with exactly this name. */
	@GetMapping
	String products(@RequestParam(defaultValue = "") String name, @RequestParam(defaultValue = "0") int page,
			Model model) {
		PagedResult<ProductResponse> products = findProducts(name, page);
		if (products.data().isEmpty() && products.totalPages() > 0) {
			// The last product of the last page was deleted, so show the page before it.
			products = findProducts(name, products.totalPages() - 1);
		}
		model.addAttribute("name", name.strip());
		model.addAttribute("products", products);
		return "manage/products";
	}

	@GetMapping("/products/new")
	String newProduct(Model model) {
		model.addAttribute("productForm", ProductForm.empty());
		return "manage/form";
	}

	@PostMapping("/products")
	String addProduct(@Valid @ModelAttribute ProductForm productForm, BindingResult errors,
			RedirectAttributes redirect) {
		if (errors.hasErrors()) {
			return "manage/form";
		}
		try {
			ProductResponse product = this.productService.createProduct(new CreateProductCmd(productForm.sku(),
					productForm.name(), productForm.descriptionOrNull(), productForm.price()));
			return saved(product, product.name() + " was added.", redirect);
		}
		catch (DuplicateSkuException ex) {
			rejectSku(errors);
			return "manage/form";
		}
	}

	@GetMapping("/products/{productId}/edit")
	String editProduct(@PathVariable ProductId productId, Model model) {
		model.addAttribute("productId", productId.value());
		model.addAttribute("productForm", ProductForm.of(this.productService.getCurrentProduct(productId)));
		return "manage/form";
	}

	@PostMapping("/products/{productId}")
	String updateProduct(@PathVariable ProductId productId, @Valid @ModelAttribute ProductForm productForm,
			BindingResult errors, Model model, RedirectAttributes redirect) {
		model.addAttribute("productId", productId.value());
		if (productForm.version() == null) {
			// Without it, the update would overwrite whatever version is current.
			model.addAttribute("error", "The form was incomplete. Open the product again and retry.");
			return "manage/form";
		}
		if (errors.hasErrors()) {
			return "manage/form";
		}
		try {
			ProductResponse product = this.productService
				.updateProduct(new UpdateProductCmd(productId, productForm.sku(), productForm.name(),
						productForm.descriptionOrNull(), productForm.price(), productForm.version()));
			return saved(product, product.name() + " was saved.", redirect);
		}
		catch (DuplicateSkuException ex) {
			rejectSku(errors);
			return "manage/form";
		}
		catch (StaleVersionException | OptimisticLockingFailureException ex) {
			redirect.addAttribute("productId", productId.value());
			redirect.addFlashAttribute("error",
					"Somebody else changed this product in the meantime. Here is the current version; try again.");
			return "redirect:/manage/products/{productId}/edit";
		}
	}

	/** Deletes the product and returns to the page and search the user came from. */
	@PostMapping("/products/{productId}/delete")
	String deleteProduct(@PathVariable ProductId productId, @RequestParam long version,
			@RequestParam(defaultValue = "") String name, @RequestParam(defaultValue = "0") int page,
			RedirectAttributes redirect) {
		try {
			this.productService.deleteProduct(productId, version);
			redirect.addFlashAttribute("message", "The product was deleted.");
		}
		catch (StaleVersionException | OptimisticLockingFailureException ex) {
			redirect.addFlashAttribute("error",
					"Not deleted: somebody else changed this product in the meantime. Check it and try again.");
		}
		redirect.addAttribute("page", page);
		redirect.addAttribute("name", name);
		return "redirect:/manage";
	}

	@GetMapping("/products/{productId}/price")
	String editPrice(@PathVariable ProductId productId, Model model) {
		ProductResponse product = this.productService.getCurrentProduct(productId);
		model.addAttribute("product", product);
		model.addAttribute("priceForm", new PriceForm(product.price(), product.version()));
		return "manage/price";
	}

	@PostMapping("/products/{productId}/price")
	String changePrice(@PathVariable ProductId productId, @Valid @ModelAttribute PriceForm priceForm,
			BindingResult errors, Model model, RedirectAttributes redirect) {
		if (errors.hasErrors()) {
			model.addAttribute("product", this.productService.getCurrentProduct(productId));
			return "manage/price";
		}
		try {
			ProductResponse product = this.productService.changePrice(productId, priceForm.price(),
					priceForm.version());
			return saved(product, product.name() + " now costs " + product.price() + ".", redirect);
		}
		catch (StaleVersionException | OptimisticLockingFailureException ex) {
			redirect.addAttribute("productId", productId.value());
			redirect.addFlashAttribute("error",
					"Somebody else changed this product in the meantime. Here is the current price; try again.");
			return "redirect:/manage/products/{productId}/price";
		}
	}

	/** Adds the example products, categories and sales that are not there yet. */
	@PostMapping("/example-data")
	String addExampleData(RedirectAttributes redirect) {
		int products = 0;
		for (CreateProductCmd example : EXAMPLES) {
			try {
				this.productService.createProduct(example);
				products++;
			}
			catch (DuplicateSkuException ex) {
				// Already there from an earlier click
			}
		}
		int categories = 0;
		for (String name : EXAMPLE_CATEGORIES) {
			if (this.categoryService.addCategoryIfMissing(name)) {
				categories++;
			}
		}
		int sales = 0;
		for (ExampleSales example : EXAMPLE_SALES) {
			this.exampleSalesService.assignCategoryIfMissing(example.sku(), example.category());
			sales += this.exampleSalesService.addSalesIfMissing(example.sku(), example.quantities());
		}
		redirect.addFlashAttribute("message", (products + categories + sales == 0) ? "The example data is already there."
				: "Example data added. New products: " + products + ", new categories: " + categories
						+ ", new sales: " + sales + ".");
		return "redirect:/manage";
	}

	private PagedResult<ProductResponse> findProducts(String name, int page) {
		PageRequest pageable = PageRequest.of(Math.max(page, 0), PAGE_SIZE);
		return name.isBlank() ? this.productService.findProducts(pageable)
				: this.productService.findProductsByName(name, pageable);
	}

	private static String saved(ProductResponse product, String message, RedirectAttributes redirect) {
		redirect.addFlashAttribute("message", message);
		redirect.addFlashAttribute("productId", product.id());
		return "redirect:/manage";
	}

	private static void rejectSku(BindingResult errors) {
		errors.rejectValue("sku", "duplicate", "Another product already uses this SKU.");
	}

	private record ExampleSales(String sku, String category, List<Integer> quantities) {

	}

}
