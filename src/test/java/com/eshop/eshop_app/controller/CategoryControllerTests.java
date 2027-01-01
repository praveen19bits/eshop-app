package com.eshop.eshop_app.controller;

import java.util.List;

import com.eshop.eshop_app.dto.CategoryResponse;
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

}
