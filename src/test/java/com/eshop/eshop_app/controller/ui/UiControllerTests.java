package com.eshop.eshop_app.controller.ui;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import com.eshop.eshop_app.dto.BestsellerListResponse;
import com.eshop.eshop_app.dto.BestsellerResponse;
import com.eshop.eshop_app.dto.CategoryResponse;
import com.eshop.eshop_app.dto.PagedResult;
import com.eshop.eshop_app.dto.ProductResponse;
import com.eshop.eshop_app.exception.DuplicateSkuException;
import com.eshop.eshop_app.exception.ResourceNotFoundException;
import com.eshop.eshop_app.exception.StaleVersionException;
import com.eshop.eshop_app.model.CategoryId;
import com.eshop.eshop_app.model.CreateProductCmd;
import com.eshop.eshop_app.model.ProductId;
import com.eshop.eshop_app.model.UpdateProductCmd;
import com.eshop.eshop_app.service.BestsellerService;
import com.eshop.eshop_app.service.CategoryService;
import com.eshop.eshop_app.service.ExampleSalesService;
import com.eshop.eshop_app.service.ProductService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest({ HomeController.class, ShopController.class, ManageController.class })
class UiControllerTests {

	private static final ProductId ID = ProductId.of("0000000000042");

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private ProductService productService;

	@MockitoBean
	private CategoryService categoryService;

	@MockitoBean
	private BestsellerService bestsellerService;

	@MockitoBean
	private ExampleSalesService exampleSalesService;

	@Test
	void showsRoles() throws Exception {
		this.mockMvc.perform(get("/")).andExpect(status().isOk()).andExpect(content().string(containsString("Priya")));
	}

	@Test
	void listsProductsAndEscapesNames() throws Exception {
		given(this.productService.findProducts(any())).willReturn(page(product("<script>x</script>", "24.99")));

		this.mockMvc.perform(get("/shop"))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("24.99")))
			.andExpect(content().string(not(containsString("<script>"))));
	}

	@Test
	void showsProduct() throws Exception {
		given(this.productService.getProduct(ID)).willReturn(product("Desk lamp", "24.99"));

		this.mockMvc.perform(get("/shop/products/{id}", ID.value()))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("24.99")));
	}

	@Test
	void showsBestsellers() throws Exception {
		given(this.bestsellerService.findBestsellers(new CategoryId("C1")))
			.willReturn(new BestsellerListResponse(new CategoryResponse("C1", "Home"),
					List.of(new BestsellerResponse(ID.value(), "Desk lamp", 5))));

		this.mockMvc.perform(get("/shop/categories/C1"))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("1. Desk lamp")))
			.andExpect(content().string(containsString("5 sold")));
	}

	@Test
	void everyShopPageLoadsTheMenu() throws Exception {
		given(this.categoryService.findCategories()).willReturn(List.of(new CategoryResponse("C1", "Home")));
		given(this.productService.findProducts(any())).willReturn(page(product("Desk lamp", "24.99")));
		given(this.productService.getProduct(ID)).willReturn(product("Desk lamp", "24.99"));

		String link = "<li><a href=\"/shop/categories/C1\">Home</a></li>";
		this.mockMvc.perform(get("/shop")).andExpect(content().string(containsString(link)));
		this.mockMvc.perform(get("/shop/products/{id}", ID.value()))
			.andExpect(content().string(containsString(link)));

		verify(this.categoryService, times(2)).findCategories();
	}

	@Test
	void showsPageForUnknownProduct() throws Exception {
		given(this.productService.getProduct(ID)).willThrow(new ResourceNotFoundException("unknown"));

		this.mockMvc.perform(get("/shop/products/{id}", ID.value()).accept(MediaType.TEXT_HTML))
			.andExpect(status().isNotFound())
			.andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML));
	}

	@Test
	void changesPrice() throws Exception {
		given(this.productService.changePrice(ID, new BigDecimal("19.99"), 3)).willReturn(product("Desk lamp", "19.99"));

		this.mockMvc.perform(post("/manage/products/{id}/price", ID.value()).param("price", "19.99").param("version", "3"))
			.andExpect(redirectedUrl("/manage"));

		verify(this.productService).changePrice(ID, new BigDecimal("19.99"), 3);
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "-1", "1.999", "abc" })
	void rejectsInvalidPrice(String price) throws Exception {
		given(this.productService.getCurrentProduct(ID)).willReturn(product("Desk lamp", "24.99"));

		this.mockMvc.perform(post("/manage/products/{id}/price", ID.value()).param("price", price).param("version", "3"))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("Enter a price")));

		verify(this.productService, never()).changePrice(any(), any(), anyLong());
	}

	@Test
	void asksAgainWhenSomebodyElseChangedTheProduct() throws Exception {
		given(this.productService.changePrice(any(), any(), anyLong())).willThrow(new StaleVersionException("stale"));

		this.mockMvc.perform(post("/manage/products/{id}/price", ID.value()).param("price", "19.99").param("version", "3"))
			.andExpect(redirectedUrl("/manage/products/0000000000042/price"));
	}

	@Test
	void addsOnlyMissingExampleData() throws Exception {
		given(this.productService.createProduct(any())).willThrow(new DuplicateSkuException("EXAMPLE-P1"))
			.willReturn(product("Wall clock", "15.99"));

		given(this.categoryService.addCategoryIfMissing("Home")).willReturn(true);

		this.mockMvc.perform(post("/manage/example-data"))
			.andExpect(redirectedUrl("/manage"))
			.andExpect(flash().attribute("message", "Example data added. New products: 2, new categories: 1, new sales: 0."));
	}

	@Test
	void managerSearchesByName() throws Exception {
		given(this.productService.findProductsByName(any(), any())).willReturn(page(product("Desk lamp", "24.99")));

		this.mockMvc.perform(get("/manage").param("name", "Desk lamp"))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("Products 1 to 1 of 1")));

		verify(this.productService).findProductsByName("Desk lamp", PageRequest.of(0, 10));
	}

	@Test
	void managerMovesBetweenPagesOfASearch() throws Exception {
		given(this.productService.findProductsByName(any(), any())).willReturn(
				new PagedResult<>(List.of(product("Desk lamp", "24.99")), 25, 1, 10, 3, false, false, true, true));

		this.mockMvc.perform(get("/manage").param("name", "Desk lamp").param("page", "1"))
			.andExpect(content().string(containsString("Page 2 of 3")))
			.andExpect(content().string(containsString("/manage?page=0&amp;name=Desk%20lamp")))
			.andExpect(content().string(containsString("/manage?page=2&amp;name=Desk%20lamp")));
	}

	@Test
	void showsTheLastPageWhenThePageIsGone() throws Exception {
		given(this.productService.findProducts(PageRequest.of(1, 10)))
			.willReturn(new PagedResult<>(List.of(), 10, 1, 10, 1, false, true, false, true));
		given(this.productService.findProducts(PageRequest.of(0, 10))).willReturn(page(product("Desk lamp", "24.99")));

		this.mockMvc.perform(get("/manage").param("page", "1"))
			.andExpect(content().string(containsString("Desk lamp")));
	}

	@Test
	void addsProduct() throws Exception {
		given(this.productService.createProduct(new CreateProductCmd("SKU-1", "Chair", null, new BigDecimal("49.50"))))
			.willReturn(product("Chair", "49.50"));

		this.mockMvc.perform(get("/manage/products/new")).andExpect(status().isOk());
		this.mockMvc
			.perform(post("/manage/products").param("sku", "SKU-1")
				.param("name", "Chair")
				.param("description", " ")
				.param("price", "49.50"))
			.andExpect(redirectedUrl("/manage"))
			.andExpect(flash().attribute("message", "Chair was added."));
	}

	@Test
	void keepsTheFormWhenInputIsInvalidOrTheSkuIsTaken() throws Exception {
		given(this.productService.createProduct(any())).willThrow(new DuplicateSkuException("SKU-1"));

		// Text instead of a number is reported alone: Spring then skips the other checks.
		this.mockMvc.perform(post("/manage/products").param("sku", "S").param("name", "N").param("price", "abc"))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("Enter a price")));
		this.mockMvc.perform(post("/manage/products").param("sku", "").param("name", "").param("price", "-1"))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("Enter a SKU.")))
			.andExpect(content().string(containsString("Enter a name.")))
			.andExpect(content().string(containsString("Enter a price")));
		verify(this.productService, never()).createProduct(any());

		this.mockMvc.perform(post("/manage/products").param("sku", "SKU-1").param("name", "Chair").param("price", "1"))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("Another product already uses this SKU.")))
			.andExpect(content().string(containsString("value=\"Chair\"")));
	}

	@Test
	void editsProduct() throws Exception {
		given(this.productService.getCurrentProduct(ID)).willReturn(product("Desk lamp", "24.99"));
		given(this.productService.updateProduct(any())).willReturn(product("Big lamp", "30.00"));

		this.mockMvc.perform(get("/manage/products/{id}/edit", ID.value()))
			.andExpect(content().string(containsString("value=\"Desk lamp\"")));
		this.mockMvc
			.perform(post("/manage/products/{id}", ID.value()).param("sku", "SKU-42")
				.param("name", "Big lamp")
				.param("description", "Large")
				.param("price", "30.00")
				.param("version", "3"))
			.andExpect(redirectedUrl("/manage"));

		verify(this.productService)
			.updateProduct(new UpdateProductCmd(ID, "SKU-42", "Big lamp", "Large", new BigDecimal("30.00"), 3L));
	}

	@Test
	void neverEditsWithoutACurrentVersion() throws Exception {
		given(this.productService.updateProduct(any())).willThrow(new StaleVersionException("stale"));

		this.mockMvc
			.perform(post("/manage/products/{id}", ID.value()).param("sku", "S").param("name", "N").param("price", "1"))
			.andExpect(status().isOk());
		verify(this.productService, never()).updateProduct(any());

		this.mockMvc
			.perform(post("/manage/products/{id}", ID.value()).param("sku", "S")
				.param("name", "N")
				.param("price", "1")
				.param("version", "2"))
			.andExpect(redirectedUrl("/manage/products/0000000000042/edit"));
	}

	@Test
	void deletesProductAndReturnsToTheSamePage() throws Exception {
		this.mockMvc.perform(post("/manage/products/{id}/delete", ID.value()).param("version", "3").param("page", "2"))
			.andExpect(redirectedUrl("/manage?page=2&name="))
			.andExpect(flash().attribute("message", "The product was deleted."));

		verify(this.productService).deleteProduct(ID, 3L);
	}

	@Test
	void doesNotDeleteAProductSomebodyElseChanged() throws Exception {
		willThrow(new StaleVersionException("stale")).given(this.productService).deleteProduct(ID, 2L);

		this.mockMvc.perform(post("/manage/products/{id}/delete", ID.value()).param("version", "2"))
			.andExpect(redirectedUrl("/manage?page=0&name="))
			.andExpect(flash().attributeExists("error"));
	}

	private static ProductResponse product(String name, String price) {
		Instant now = Instant.parse("2027-01-01T00:00:00Z");
		return new ProductResponse(ID.value(), "SKU-42", name, null, new BigDecimal(price), 3, now, now);
	}

	private static PagedResult<ProductResponse> page(ProductResponse product) {
		return new PagedResult<>(List.of(product), 1, 0, 12, 1, true, true, false, false);
	}

}
