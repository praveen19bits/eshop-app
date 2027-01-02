package com.eshop.eshop_app.service;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

import com.eshop.eshop_app.config.CacheConfig;
import com.eshop.eshop_app.dto.BestsellerResponse;
import com.eshop.eshop_app.entity.CategoryEntity;
import com.eshop.eshop_app.entity.ProductEntity;
import com.eshop.eshop_app.exception.ResourceNotFoundException;
import com.eshop.eshop_app.mapper.ProductMapper;
import com.eshop.eshop_app.model.CategoryId;
import com.eshop.eshop_app.model.ProductId;
import com.eshop.eshop_app.repository.CategoryRepository;
import com.eshop.eshop_app.repository.ProductRepository;
import com.eshop.eshop_app.repository.SaleRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/** Lesson 9 in LNP/caching: the shop keeps working when Redis doesn't answer or is full. */
@SpringBootTest(classes = { CacheConfig.class, ProductService.class, ProductMapper.class, BestsellerService.class },
		webEnvironment = WebEnvironment.NONE)
@ImportAutoConfiguration(DataRedisAutoConfiguration.class)
@Testcontainers
@Timeout(20)
class CacheFailureTests {

	/** Far below the 60 s that a request waits by default. Each command for Redis may take 0.5 s. */
	private static final Duration SOON = Duration.ofSeconds(5);

	@Container
	@ServiceConnection(name = "redis")
	static final GenericContainer<?> REDIS = new GenericContainer<>("redis:8-alpine").withExposedPorts(6379);

	@Autowired
	private ProductService productService;

	@Autowired
	private BestsellerService bestsellerService;

	@Autowired
	private StringRedisTemplate redis;

	@MockitoBean
	private ProductRepository products;

	@MockitoBean
	private CategoryRepository categories;

	@MockitoBean
	private SaleRepository sales;

	private final ProductEntity lamp = ProductEntity.create("LAMP", "Lamp", null, new BigDecimal("24.99"));

	private final ProductId lampId = this.lamp.getId();

	private final CategoryEntity home = CategoryEntity.create("Home");

	private final CategoryId homeId = this.home.getId();

	private boolean frozen;

	@BeforeEach
	void setUp() {
		ReflectionTestUtils.setField(this.lamp, "version", 0L);
		given(this.products.getRequired(this.lampId)).willReturn(this.lamp);
		given(this.categories.findById(this.homeId)).willReturn(Optional.of(this.home));
		given(this.sales.findBestsellers(eq(this.homeId), any()))
			.willReturn(List.of(new BestsellerResponse("P1", "Lamp", 5)));
	}

	@AfterEach
	void repairRedis() throws Exception {
		if (this.frozen) {
			REDIS.getDockerClient().unpauseContainerCmd(REDIS.getContainerId()).exec();
		}
		redisCli("CONFIG", "SET", "maxmemory", "0");
	}

	@Test
	void readsProductFromDatabaseWhenRedisDoesNotAnswer() {
		freezeRedis();
		long start = System.nanoTime();

		assertThat(this.productService.getProduct(this.lampId).name()).isEqualTo("Lamp");

		assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(SOON);
	}

	@Test
	void runsBestsellerQueryOnceWhenRedisDoesNotAnswer() {
		freezeRedis();

		assertThat(this.bestsellerService.findBestsellers(this.homeId).data()).hasSize(1);

		verify(this.sales, times(1)).findBestsellers(any(), any());
	}

	@Test
	void unknownCategoryIsStillNotFoundWhenRedisDoesNotAnswer() {
		freezeRedis();

		assertThatExceptionOfType(ResourceNotFoundException.class)
			.isThrownBy(() -> this.bestsellerService.findBestsellers(CategoryEntity.create("Other").getId()));
	}

	@Test
	void deletesProductWhenRedisDoesNotAnswer() {
		freezeRedis();

		this.productService.deleteProduct(this.lampId, null);

		verify(this.products).delete(this.lamp);
	}

	@Test
	void worksWithoutRememberingWhenRedisIsFull() throws Exception {
		// Less than Redis needs for itself, so there is no room for any entry.
		redisCli("CONFIG", "SET", "maxmemory", "1mb");

		assertThat(this.productService.getProduct(this.lampId).name()).isEqualTo("Lamp");
		assertThat(this.bestsellerService.findBestsellers(this.homeId).data()).hasSize(1);

		assertThat(this.redis.keys("*")).isEmpty();
	}

	/** The container keeps its connections open but no longer answers. */
	private void freezeRedis() {
		REDIS.getDockerClient().pauseContainerCmd(REDIS.getContainerId()).exec();
		this.frozen = true;
	}

	private static void redisCli(String... command) throws Exception {
		String[] line = new String[command.length + 1];
		line[0] = "redis-cli";
		System.arraycopy(command, 0, line, 1, command.length);
		assertThat(REDIS.execInContainer(line).getStdout()).contains("OK");
	}

}
