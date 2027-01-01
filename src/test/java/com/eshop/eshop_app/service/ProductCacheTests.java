package com.eshop.eshop_app.service;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.function.Consumer;
import java.util.stream.Stream;

import com.eshop.eshop_app.config.CacheConfig;
import com.eshop.eshop_app.dto.ProductResponse;
import com.eshop.eshop_app.entity.ProductEntity;
import com.eshop.eshop_app.exception.StaleVersionException;
import com.eshop.eshop_app.mapper.ProductMapper;
import com.eshop.eshop_app.model.ProductId;
import com.eshop.eshop_app.model.UpdateProductCmd;
import com.eshop.eshop_app.repository.ProductRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/** Runs the service with the real cache settings and a real Redis, but without a database. */
@SpringBootTest(classes = { CacheConfig.class, ProductService.class, ProductMapper.class,
		ProductCacheTests.Transactions.class }, webEnvironment = WebEnvironment.NONE)
@ImportAutoConfiguration(DataRedisAutoConfiguration.class)
@Testcontainers
class ProductCacheTests {

	private static final BigDecimal OLD = new BigDecimal("24.99");

	private static final BigDecimal NEW = new BigDecimal("19.99");

	@Container
	@ServiceConnection(name = "redis")
	static final GenericContainer<?> REDIS = new GenericContainer<>("redis:8-alpine").withExposedPorts(6379);

	@Autowired
	private ProductService service;

	@Autowired
	private CacheManager cacheManager;

	@Autowired
	private RedisConnectionFactory connectionFactory;

	@Autowired
	private StringRedisTemplate redis;

	@MockitoBean
	private ProductRepository repository;

	@MockitoBean
	private PlatformTransactionManager transactionManager;

	private final ProductEntity lamp = product("LAMP");

	private final ProductEntity clock = product("CLOCK");

	@BeforeEach
	void setUp() {
		cache().clear();
		given(this.repository.getRequired(this.lamp.getId())).willReturn(this.lamp);
		given(this.repository.getRequired(this.clock.getId())).willReturn(this.clock);
		// Without a status, Spring would skip the commit.
		given(this.transactionManager.getTransaction(any())).willAnswer((invocation) -> new SimpleTransactionStatus());
		given(this.repository.saveAndFlush(any())).willAnswer((invocation) -> invocation.getArgument(0));
	}

	@Test
	void keepsOneCopyPerProduct() {
		for (int i = 0; i < 3; i++) {
			assertThat(this.service.getProduct(this.lamp.getId()).sku()).isEqualTo("LAMP");
			assertThat(this.service.getProduct(this.clock.getId()).sku()).isEqualTo("CLOCK");
		}

		verify(this.repository, times(1)).getRequired(this.lamp.getId());
		verify(this.repository, times(1)).getRequired(this.clock.getId());
	}

	static Stream<Consumer<Change>> changes() {
		return Stream.of((change) -> change.service().changePrice(change.id(), NEW, 0),
				(change) -> change.service()
					.updateProduct(new UpdateProductCmd(change.id(), "LAMP", "Lamp", null, NEW, 0L)),
				(change) -> change.service().deleteProduct(change.id(), 0L));
	}

	/** Changing the price, editing and deleting: each must remove the copy, and only that one. */
	@ParameterizedTest
	@MethodSource("changes")
	void everyChangeRemovesOnlyTheCopyOfThatProduct(Consumer<Change> change) {
		this.service.getProduct(this.lamp.getId());
		this.service.getProduct(this.clock.getId());

		change.accept(new Change(this.service, this.lamp.getId()));

		assertThat(cache().get(this.lamp.getId())).isNull();
		assertThat(cache().get(this.clock.getId())).isNotNull();
	}

	/** Removed before the commit, a reader could store the old product again. */
	@Test
	void removesTheCopyAfterTheCommit() {
		this.service.getProduct(this.lamp.getId());
		boolean[] copyThereAtCommit = new boolean[1];
		willAnswer((invocation) -> {
			copyThereAtCommit[0] = cache().get(this.lamp.getId()) != null;
			return null;
		}).given(this.transactionManager).commit(any());

		this.service.changePrice(this.lamp.getId(), NEW, 0);

		assertThat(copyThereAtCommit[0]).isTrue();
		assertThat(this.service.getProduct(this.lamp.getId()).price()).isEqualTo(NEW);
	}

	@Test
	void keepsTheCopyWhenTheChangeIsRejected() {
		this.service.getProduct(this.lamp.getId());

		assertThatExceptionOfType(StaleVersionException.class)
			.isThrownBy(() -> this.service.changePrice(this.lamp.getId(), NEW, 7));

		assertThat(cache().get(this.lamp.getId())).isNotNull();
	}

	@Test
	void readsTheCurrentProductFromTheDatabase() {
		this.service.getProduct(this.lamp.getId());
		this.lamp.replaceDetails("LAMP", "Lamp", null, NEW);

		assertThat(this.service.getProduct(this.lamp.getId()).price()).isEqualTo(OLD);
		assertThat(this.service.getCurrentProduct(this.lamp.getId()).price()).isEqualTo(NEW);
	}

	@Test
	void copiesExpireAfterAMinute() {
		this.service.getProduct(this.lamp.getId());

		assertThat(this.redis.getExpire(redisKey())).isBetween(50L, 60L);
	}

	/** Lesson 4 in LNP/caching: with a cache in memory, the other instance kept the old price. */
	@Test
	void otherInstanceSharesTheCopyAndItsEviction() {
		Cache otherInstance = new CacheConfig()
			.cacheManager("maximumSize=1", Duration.ofSeconds(60), Duration.ofMinutes(5), this.connectionFactory)
			.getCache(CacheConfig.PRODUCTS);
		ProductResponse product = this.service.getProduct(this.lamp.getId());
		assertThat(otherInstance.get(this.lamp.getId(), ProductResponse.class)).isEqualTo(product);

		this.service.changePrice(this.lamp.getId(), NEW, 0);

		assertThat(otherInstance.get(this.lamp.getId())).isNull();
	}

	/** Every field must survive the way to Redis and back, and the key must stay readable. */
	@Test
	void storesTheProductAsJson() {
		Instant time = Instant.parse("2027-01-01T06:30:24.323812Z");
		ProductResponse product = new ProductResponse(this.lamp.getId().value(), "LAMP", "L\u00e4mp", null,
				new BigDecimal("24.50"), 3, time, time);

		cache().put(this.lamp.getId(), product);

		assertThat(this.redis.opsForValue().get(redisKey())).startsWith("{").contains("\"price\":24.50");
		assertThat(cache().get(this.lamp.getId(), ProductResponse.class)).isEqualTo(product);
	}

	private String redisKey() {
		return "products::" + this.lamp.getId().value();
	}

	private Cache cache() {
		return this.cacheManager.getCache(CacheConfig.PRODUCTS);
	}

	private static ProductEntity product(String sku) {
		ProductEntity product = ProductEntity.create(sku, sku, null, OLD);
		// Normally set by the database layer.
		ReflectionTestUtils.setField(product, "version", 0L);
		return product;
	}

	record Change(ProductService service, ProductId id) {

	}

	@EnableTransactionManagement
	static class Transactions {

	}

}
