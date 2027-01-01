package com.eshop.eshop_app.config;

import java.time.Duration;
import java.util.List;

import com.eshop.eshop_app.dto.ProductResponse;
import com.eshop.eshop_app.model.ProductId;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.cache.support.CompositeCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.cache.RedisCacheWriter;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.JacksonJsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext.SerializationPair;

/**
 * Turns on {@code @Cacheable} and decides where each cache lives: the category menu in the memory
 * of each app instance, the products in Redis, shared by all instances. Explained in LNP/caching.
 */
// The order puts the cache in front of the transaction, which has the lowest precedence. A
// cached answer then needs no transaction and no database connection, and a changed product is
// evicted only after the change is committed.
@Configuration
@EnableCaching(order = Ordered.LOWEST_PRECEDENCE - 1)
public class CacheConfig {

	/** Holds the category menu as one entry. In memory, separate in each app instance. */
	public static final String CATEGORIES = "categories";

	/** Holds one entry per product, with its {@code ProductId} as the key. In Redis. */
	public static final String PRODUCTS = "products";

	/** Looks up each cache by its name, so {@code @Cacheable} doesn't need to know where it is. */
	@Bean
	public CacheManager cacheManager(@Value("${eshop.cache.categories.spec}") String categoriesSpec,
			@Value("${eshop.cache.products.time-to-live}") Duration productsTimeToLive,
			RedisConnectionFactory connectionFactory) {
		return new CompositeCacheManager(inMemory(categoriesSpec), redis(productsTimeToLive, connectionFactory));
	}

	private static CacheManager inMemory(String spec) {
		CaffeineCacheManager manager = new CaffeineCacheManager();
		manager.setCacheSpecification(spec);
		manager.setCacheNames(List.of(CATEGORIES));
		return manager;
	}

	private static CacheManager redis(Duration timeToLive, RedisConnectionFactory connectionFactory) {
		// By default, Redis is told to evict in the background, and the next read could still
		// find the old product.
		RedisCacheWriter writer = RedisCacheWriter.create(connectionFactory,
				(configurer) -> configurer.immediateWrites().collectStatistics());
		RedisCacheConfiguration products = RedisCacheConfiguration.defaultCacheConfig()
			.entryTtl(timeToLive)
			.disableCachingNullValues()
			.serializeValuesWith(
					SerializationPair.fromSerializer(new JacksonJsonRedisSerializer<>(ProductResponse.class)));
		// Without it, keys would look like "products::ProductId[value=0SQ32JS7W891V]".
		products.configureKeyConverters(
				(registry) -> registry.addConverter(ProductId.class, String.class, ProductId::value));
		RedisCacheManager manager = RedisCacheManager.builder(writer)
			.withCacheConfiguration(PRODUCTS, products)
			.disableCreateOnMissingCache()
			.build();
		// Spring calls this only on beans. It creates the cache at startup, which its metrics need.
		manager.afterPropertiesSet();
		return manager;
	}

}
