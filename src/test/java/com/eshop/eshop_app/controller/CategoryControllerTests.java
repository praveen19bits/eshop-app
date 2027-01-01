package com.eshop.eshop_app.controller;

import java.util.List;

import com.eshop.eshop_app.dto.BestsellerListResponse;
import com.eshop.eshop_app.dto.BestsellerResponse;
import com.eshop.eshop_app.dto.CategoryResponse;
import com.eshop.eshop_app.exception.ResourceNotFoundException;
import com.eshop.eshop_app.model.CategoryId;
import com.eshop.eshop_app.service.BestsellerService;
import com.eshop.eshop_app.service.CategoryService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(CategoryController.class)
class CategoryControllerTests {

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private CategoryService categoryService;

	@MockitoBean
	private BestsellerService bestsellerService;

	@Test
	void listsCategories() throws Exception {
		given(this.categoryService.findCategories())
			.willReturn(List.of(new CategoryResponse("C2", "Electronics"), new CategoryResponse("C1", "Home")));

		this.mockMvc.perform(get("/api/categories"))
			.andExpect(status().isOk())
			.andExpect(header().string("Cache-Control", "no-cache"))
			.andExpect(jsonPath("$.data.length()").value(2))
			.andExpect(jsonPath("$.data[0].id").value("C2"))
			.andExpect(jsonPath("$.data[0].name").value("Electronics"));
	}

	@Test
	void returnsEmptyListWithoutCategories() throws Exception {
		given(this.categoryService.findCategories()).willReturn(List.of());

		this.mockMvc.perform(get("/api/categories"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data").isEmpty());
	}

	@Test
	void listsBestsellers() throws Exception {
		given(this.bestsellerService.findBestsellers(new CategoryId("C1")))
			.willReturn(new BestsellerListResponse(new CategoryResponse("C1", "Home"),
					List.of(new BestsellerResponse("P1", "Desk lamp", 5))));

		this.mockMvc.perform(get("/api/categories/C1/bestsellers"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.category.name").value("Home"))
			.andExpect(jsonPath("$.data[0].productId").value("P1"))
			.andExpect(jsonPath("$.data[0].sold").value(5));
	}

	@Test
	void rejectsUnknownCategory() throws Exception {
		given(this.bestsellerService.findBestsellers(new CategoryId("C9")))
			.willThrow(new ResourceNotFoundException("Category 'C9' not found"));

		this.mockMvc.perform(get("/api/categories/C9/bestsellers")).andExpect(status().isNotFound());
	}

}
