package com.eshop.eshop_app.config;

import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

/**
 * Turns on {@code @Cacheable}. The caches themselves are set up in
 * {@code application.properties}, and explained in LNP/caching.
 */
// The order puts the cache in front of the transaction, which has the lowest precedence. A
// cached answer then needs no transaction and no database connection, and a changed product is
// evicted only after the change is committed.
@Configuration
@EnableCaching(order = Ordered.LOWEST_PRECEDENCE - 1)
public class CacheConfig {

	/** Holds the category menu as one entry. */
	public static final String CATEGORIES = "categories";

	/** Holds one entry per product, with its {@code ProductId} as the key. */
	public static final String PRODUCTS = "products";

}
