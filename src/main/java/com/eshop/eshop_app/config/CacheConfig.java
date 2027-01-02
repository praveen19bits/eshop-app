package com.eshop.eshop_app.config;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import com.eshop.eshop_app.dto.BestsellerListResponse;
import com.eshop.eshop_app.dto.ProductResponse;
import com.eshop.eshop_app.model.CategoryId;
import com.eshop.eshop_app.model.ProductId;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.CachingConfigurer;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.cache.interceptor.LoggingCacheErrorHandler;
import org.springframework.cache.support.CompositeCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.cache.RedisCacheWriter;
import org.springframework.data.redis.cache.RedisCacheWriter.CacheLockingConfigurer;
import org.springframework.data.redis.cache.RedisCacheWriter.TtlFunction;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.JacksonJsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext.SerializationPair;

/**
 * Turns on {@code @Cacheable} and decides where each cache lives: the category menu in the memory
 * of each app instance, products and bestsellers in Redis, shared by all instances. Explained in
 * LNP/caching.
 */
// The order puts the cache in front of the transaction, which has the lowest precedence. A
// cached answer then needs no transaction and no database connection, and a changed product is
// evicted only after the change is committed.
@Configuration
@EnableCaching(order = Ordered.LOWEST_PRECEDENCE - 1)
public class CacheConfig implements CachingConfigurer {

	/** Holds the category menu as one entry. In memory, separate in each app instance. */
	public static final String CATEGORIES = "categories";

	/** Holds one entry per product, with its {@code ProductId} as the key. In Redis. */
	public static final String PRODUCTS = "products";

	/** Holds one bestseller list per category, with its {@code CategoryId} as the key. In Redis. */
	public static final String BESTSELLERS = "bestsellers";

	/**
	 * How long a lock can stay when nobody removes it, because its app instance crashed. Longer than
	 * the slowest query behind a locked cache. If a query takes even longer, a second one may start.
	 */
	private static final Duration LOCK_TIMEOUT = Duration.ofSeconds(10);

	/**
	 * How long a waiting request sleeps before it looks at the lock again. Waiting requests get the
	 * lock one after the other, so a long sleep adds up. A short one means more commands for Redis.
	 */
	private static final Duration LOCK_CHECK_INTERVAL = Duration.ofMillis(10);

	/** Looks up each cache by its name, so {@code @Cacheable} doesn't need to know where it is. */
	@Bean
	public CacheManager cacheManager(@Value("${eshop.cache.categories.spec}") String categoriesSpec,
			@Value("${eshop.cache.products.time-to-live}") Duration productsTimeToLive,
			@Value("${eshop.cache.bestsellers.time-to-live}") Duration bestsellersTimeToLive,
			RedisConnectionFactory connectionFactory) {
		return new CompositeCacheManager(inMemory(categoriesSpec),
				redis(writer(connectionFactory, CacheLockingConfigurer::disable),
						Map.of(PRODUCTS, redisCache(ProductResponse.class, productsTimeToLive))),
				// The lock lets only one request run the expensive query, in all app instances together.
				// It needs @Cacheable(sync = true), and it locks the lists of all categories.
				redis(writer(connectionFactory,
						(locking) -> locking.enable((lock) -> lock.sleepTime(LOCK_CHECK_INTERVAL)
							.lockTimeout(TtlFunction.just(LOCK_TIMEOUT)))),
						Map.of(BESTSELLERS, redisCache(BestsellerListResponse.class, bestsellersTimeToLive))));
	}

	/**
	 * Keeps the shop working without Redis: a cache that fails is logged as a warning and counts as
	 * a miss. If an eviction fails, the old product can be shown until its entry expires.
	 */
	@Override
	public CacheErrorHandler errorHandler() {
		return new LoggingCacheErrorHandler();
	}

	private static CacheManager inMemory(String spec) {
		CaffeineCacheManager manager = new CaffeineCacheManager();
		manager.setCacheSpecification(spec);
		manager.setCacheNames(List.of(CATEGORIES));
		return manager;
	}

	/** Sends the commands of a cache to Redis. */
	private static RedisCacheWriter writer(RedisConnectionFactory connectionFactory,
			Consumer<CacheLockingConfigurer> locking) {
		// By default, Redis is told to evict in the background, and the next read could still
		// find the old product.
		return RedisCacheWriter.create(connectionFactory,
				(configurer) -> configurer.immediateWrites().collectStatistics().cacheLocking(locking));
	}

	private static CacheManager redis(RedisCacheWriter writer, Map<String, RedisCacheConfiguration> caches) {
		RedisCacheManager manager = RedisCacheManager.builder(writer)
			.withInitialCacheConfigurations(caches)
			.disableCreateOnMissingCache()
			.build();
		// Spring calls this only on beans. It creates the caches at startup, which their metrics need.
		manager.afterPropertiesSet();
		return manager;
	}

	/** Settings of one cache in Redis, which holds values of this type as JSON. */
	private static RedisCacheConfiguration redisCache(Class<?> type, Duration timeToLive) {
		RedisCacheConfiguration configuration = RedisCacheConfiguration.defaultCacheConfig()
			.entryTtl(timeToLive)
			.disableCachingNullValues()
			.serializeValuesWith(SerializationPair.fromSerializer(new JacksonJsonRedisSerializer<>(type)));
		// Without them, keys would look like "products::ProductId[value=0SQ32JS7W891V]".
		configuration.configureKeyConverters((registry) -> {
			registry.addConverter(ProductId.class, String.class, ProductId::value);
			registry.addConverter(CategoryId.class, String.class, CategoryId::value);
		});
		return configuration;
	}

}
