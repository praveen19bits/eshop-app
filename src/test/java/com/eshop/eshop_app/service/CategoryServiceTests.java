package com.eshop.eshop_app.service;

import com.eshop.eshop_app.repository.CategoryRepository;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class CategoryServiceTests {

	private final CategoryRepository repository = mock();

	private final CategoryService service = new CategoryService(this.repository);

	@Test
	void addsMissingCategory() {
		given(this.repository.save(any())).willAnswer((invocation) -> invocation.getArgument(0));

		assertThat(this.service.addCategoryIfMissing("Home")).isTrue();
	}

	@Test
	void keepsExistingCategory() {
		given(this.repository.existsByName("Home")).willReturn(true);

		assertThat(this.service.addCategoryIfMissing(" Home ")).isFalse();

		verify(this.repository, never()).save(any());
	}

}
