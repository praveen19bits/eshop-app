package com.eshop.eshop_app.service;

import java.util.List;

import com.eshop.eshop_app.config.CacheConfig;
import com.eshop.eshop_app.dto.CategoryResponse;
import com.eshop.eshop_app.entity.CategoryEntity;
import com.eshop.eshop_app.repository.CategoryRepository;
import com.github.benmanes.caffeine.cache.stats.CacheStats;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.cache.CacheManager;
import org.springframework.cache.caffeine.CaffeineCache;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/** Runs the service with the real cache settings, but without a database. */
@SpringBootTest(classes = { CacheConfig.class, CategoryService.class, CategoryCacheTests.Transactions.class },
		webEnvironment = WebEnvironment.NONE)
class CategoryCacheTests {

	@Autowired
	private CategoryService service;

	@Autowired
	private CacheManager cacheManager;

	@MockitoBean
	private CategoryRepository repository;

	/** The menu is not in Redis, so a fake one is enough. */
	@MockitoBean
	private RedisConnectionFactory redisConnectionFactory;

	@MockitoBean
	private PlatformTransactionManager transactionManager;

	@BeforeEach
	void emptyCache() {
		cache().clear();
	}

	@Test
	void asksTheDatabaseOnlyOnce() {
		given(this.repository.findAllByOrderByName()).willReturn(List.of(CategoryEntity.create("Home")));
		CacheStats before = cache().getNativeCache().stats();

		for (int i = 0; i < 100; i++) {
			assertThat(this.service.findCategories()).extracting(CategoryResponse::name).containsExactly("Home");
		}

		verify(this.repository, times(1)).findAllByOrderByName();
		CacheStats stats = cache().getNativeCache().stats().minus(before);
		assertThat(stats.missCount()).isEqualTo(1);
		assertThat(stats.hitCount()).isEqualTo(99);
	}

	@Test
	void cachedAnswerNeedsNoTransaction() {
		given(this.repository.findAllByOrderByName()).willReturn(List.of(CategoryEntity.create("Home")));

		this.service.findCategories();
		this.service.findCategories();

		verify(this.transactionManager, times(1)).getTransaction(any());
	}

	@Test
	void doesNotRememberAnEmptyMenu() {
		given(this.repository.findAllByOrderByName()).willReturn(List.of())
			.willReturn(List.of(CategoryEntity.create("Home")));

		assertThat(this.service.findCategories()).isEmpty();
		assertThat(this.service.findCategories()).hasSize(1);
	}

	private CaffeineCache cache() {
		return (CaffeineCache) this.cacheManager.getCache(CacheConfig.CATEGORIES);
	}

	@EnableTransactionManagement
	static class Transactions {

	}

}
