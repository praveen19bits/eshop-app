package com.eshop.eshop_app.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import com.eshop.eshop_app.config.CacheConfig;
import com.eshop.eshop_app.config.JpaConfig;
import com.eshop.eshop_app.dto.BestsellerResponse;
import com.eshop.eshop_app.entity.CategoryEntity;
import com.eshop.eshop_app.entity.ProductEntity;
import com.eshop.eshop_app.entity.SaleEntity;
import com.eshop.eshop_app.exception.ResourceNotFoundException;
import com.eshop.eshop_app.model.CategoryId;
import com.eshop.eshop_app.repository.CategoryRepository;
import com.eshop.eshop_app.repository.ProductRepository;
import com.eshop.eshop_app.repository.SaleRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/** Runs the query and the cache for real, with the example of LNP/caching/00-start-here.md. */
@DataJpaTest
@ImportAutoConfiguration(DataRedisAutoConfiguration.class)
@Import({ BestsellerService.class, ExampleSalesService.class, CacheConfig.class, JpaConfig.class })
@Testcontainers
class BestsellerTests {

	@Container
	@ServiceConnection
	static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:19-alpine");

	@Container
	@ServiceConnection(name = "redis")
	static final GenericContainer<?> REDIS = new GenericContainer<>("redis:8-alpine").withExposedPorts(6379);

	@Autowired
	private BestsellerService service;

	@Autowired
	private ExampleSalesService exampleSales;

	@Autowired
	private CategoryRepository categories;

	@Autowired
	private ProductRepository products;

	@Autowired
	private SaleRepository sales;

	@Autowired
	private StringRedisTemplate redis;

	private CategoryId home;

	private ProductEntity lamp;

	@BeforeEach
	void addExample() {
		// Every test creates new categories, so the cached lists of other tests don't matter.
		this.home = this.categories.save(CategoryEntity.create("Home")).getId();
		this.categories.save(CategoryEntity.create("Electronics"));
		this.lamp = addProduct("LAMP", "Home", 2, 3);
		addProduct("CLOCK", "Home", 1);
		addProduct("HEADPHONES", "Electronics", 4);
	}

	@Test
	void addsUpTheSalesOfTheCategory() {
		assertThat(this.service.findBestsellers(this.home).category().name()).isEqualTo("Home");
		assertThat(this.service.findBestsellers(this.home).data()).extracting(BestsellerResponse::name)
			.containsExactly("LAMP", "CLOCK");
		assertThat(this.service.findBestsellers(this.home).data()).extracting(BestsellerResponse::sold)
			.containsExactly(5L, 1L);
	}

	@Test
	void keepsTheListForFiveMinutes() {
		this.service.findBestsellers(this.home);
		this.sales.save(SaleEntity.create(this.lamp, 100, Instant.now()));

		assertThat(this.service.findBestsellers(this.home).data().getFirst().sold()).isEqualTo(5);
		assertThat(this.redis.getExpire("bestsellers::" + this.home.value())).isBetween(290L, 300L);

		this.redis.delete("bestsellers::" + this.home.value());
		assertThat(this.service.findBestsellers(this.home).data().getFirst().sold()).isEqualTo(105);
	}

	@Test
	void doesNotRememberAnEmptyList() {
		CategoryId garden = this.categories.save(CategoryEntity.create("Garden")).getId();

		assertThat(this.service.findBestsellers(garden).data()).isEmpty();
		assertThat(this.redis.hasKey("bestsellers::" + garden.value())).isFalse();
	}

	@Test
	void rejectsUnknownCategory() {
		assertThatExceptionOfType(ResourceNotFoundException.class)
			.isThrownBy(() -> this.service.findBestsellers(new CategoryId("unknown")));
	}

	@Test
	void addsExampleSalesOnlyOnce() {
		assertThat(this.exampleSales.addSalesIfMissing("LAMP", List.of(7))).isZero();
		assertThat(this.exampleSales.addSalesIfMissing("unknown", List.of(7))).isZero();
		assertThat(this.sales.count()).isEqualTo(4);
	}

	@Test
	void deletingAProductDeletesItsSales() {
		this.products.delete(this.lamp);
		this.products.flush();

		assertThat(this.sales.count()).isEqualTo(2);
	}

	private ProductEntity addProduct(String sku, String category, Integer... quantities) {
		ProductEntity product = this.products.save(ProductEntity.create(sku, sku, null, BigDecimal.TEN));
		this.products.flush();
		this.exampleSales.assignCategoryIfMissing(sku, category);
		this.exampleSales.addSalesIfMissing(sku, List.of(quantities));
		return product;
	}

}
