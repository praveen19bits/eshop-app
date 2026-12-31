package com.eshop.eshop_app.controller;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import com.eshop.eshop_app.dto.PagedResult;
import com.eshop.eshop_app.dto.ProductResponse;
import com.eshop.eshop_app.service.ProductService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ProductController.class)
class ProductControllerTests {

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private ProductService productService;

	@Test
	void findsProductsByName() throws Exception {
		Instant now = Instant.parse("2026-01-01T00:00:00Z");
		ProductResponse product = new ProductResponse("0000000000042", "SEED-42", "Product 42", null,
				new BigDecimal("9.99"), 0, now, now);
		given(this.productService.findProductsByName(eq("Product 42"), any()))
			.willReturn(new PagedResult<>(List.of(product), 1, 0, 5, 1, true, true, false, false));

		this.mockMvc.perform(get("/api/products").param("name", "Product 42").param("size", "5"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.totalElements").value(1))
			.andExpect(jsonPath("$.data[0].name").value("Product 42"));

		verify(this.productService).findProductsByName("Product 42", PageRequest.of(0, 5));
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "   " })
	void rejectsBlankName(String name) throws Exception {
		this.mockMvc.perform(get("/api/products").param("name", name))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

		verifyNoInteractions(this.productService);
	}

	@Test
	void rejectsTooLongName() throws Exception {
		this.mockMvc.perform(get("/api/products").param("name", "x".repeat(201)))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
	}

	@Test
	void listsAllProductsWithoutName() throws Exception {
		given(this.productService.findProducts(any()))
			.willReturn(new PagedResult<>(List.of(), 0, 0, 20, 0, true, true, false, false));

		this.mockMvc.perform(get("/api/products")).andExpect(status().isOk());

		verify(this.productService).findProducts(any());
	}

}
