package com.eshop.eshop_app.service;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import com.eshop.eshop_app.config.CacheConfig;
import com.eshop.eshop_app.dto.BestsellerListResponse;
import com.eshop.eshop_app.dto.BestsellerResponse;
import com.eshop.eshop_app.dto.CategoryResponse;
import com.eshop.eshop_app.entity.CategoryEntity;
import com.eshop.eshop_app.model.CategoryId;
import com.eshop.eshop_app.repository.CategoryRepository;
import com.eshop.eshop_app.repository.SaleRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.cache.Cache;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/** Lesson 8 in LNP/caching: many requests miss at the same time. With a real Redis, without a database. */
@SpringBootTest(classes = { CacheConfig.class, BestsellerService.class }, webEnvironment = WebEnvironment.NONE)
@ImportAutoConfiguration(DataRedisAutoConfiguration.class)
@Testcontainers
@Timeout(60)
class BestsellerStampedeTests {

	private static final String LOCK = "bestsellers~lock";

	@Container
	@ServiceConnection(name = "redis")
	static final GenericContainer<?> REDIS = new GenericContainer<>("redis:8-alpine").withExposedPorts(6379);

	@Autowired
	private BestsellerService service;

	@Autowired
	private RedisConnectionFactory connectionFactory;

	@Autowired
	private StringRedisTemplate redis;

	@MockitoBean
	private CategoryRepository categories;

	@MockitoBean
	private SaleRepository sales;

	private final CategoryEntity home = CategoryEntity.create("Home");

	private final CategoryId homeId = this.home.getId();

	@BeforeEach
	void setUp() {
		given(this.categories.findById(this.homeId)).willReturn(Optional.of(this.home));
	}

	@Test
	void onlyOneOfManyRequestsRunsTheQuery() throws Exception {
		given(this.sales.findBestsellers(eq(this.homeId), any())).willAnswer((invocation) -> {
			Thread.sleep(300);
			return List.of(new BestsellerResponse("P1", "Lamp", 5));
		});
		int visitors = 30;
		CountDownLatch start = new CountDownLatch(1);
		Callable<BestsellerListResponse> visit = () -> {
			start.await();
			return this.service.findBestsellers(this.homeId);
		};

		try (ExecutorService threads = Executors.newFixedThreadPool(visitors)) {
			List<Future<BestsellerListResponse>> visits = Stream.generate(() -> threads.submit(visit))
				.limit(visitors)
				.toList();
			start.countDown();
			for (Future<BestsellerListResponse> result : visits) {
				assertThat(result.get().data()).extracting(BestsellerResponse::name).containsExactly("Lamp");
			}
		}

		verify(this.sales, times(1)).findBestsellers(any(), any());
	}

	@Test
	void waitsForTheListOfAnotherInstance() throws Exception {
		Cache otherInstance = new CacheConfig()
			.cacheManager("maximumSize=1", Duration.ofSeconds(60), Duration.ofMinutes(5), this.connectionFactory)
			.getCache(CacheConfig.BESTSELLERS);
		BestsellerListResponse list = new BestsellerListResponse(new CategoryResponse(this.homeId.value(), "Home"),
				List.of(new BestsellerResponse("P2", "Clock", 1)));
		CountDownLatch otherHasTheLock = new CountDownLatch(1);

		try (ExecutorService thread = Executors.newSingleThreadExecutor()) {
			Future<BestsellerListResponse> other = thread.submit(() -> otherInstance.get(this.homeId, () -> {
				otherHasTheLock.countDown();
				Thread.sleep(300);
				return list;
			}));
			otherHasTheLock.await();

			assertThat(this.service.findBestsellers(this.homeId)).isEqualTo(list);
			assertThat(other.get()).isEqualTo(list);
		}

		verify(this.sales, never()).findBestsellers(any(), any());
	}

	/** Otherwise a crashed app instance would block the page for everybody, forever. */
	@Test
	void lockDisappearsByItself() {
		given(this.sales.findBestsellers(eq(this.homeId), any())).willAnswer((invocation) -> {
			assertThat(this.redis.getExpire(LOCK, TimeUnit.MILLISECONDS)).isBetween(1L, 10_000L);
			return List.of();
		});

		assertThat(this.service.findBestsellers(this.homeId).data()).isEmpty();
	}

	@Test
	void failedQueryRemovesTheLock() {
		given(this.sales.findBestsellers(eq(this.homeId), any())).willThrow(new IllegalStateException("Query failed"));

		assertThatIllegalStateException().isThrownBy(() -> this.service.findBestsellers(this.homeId));

		assertThat(this.redis.hasKey(LOCK)).isFalse();
	}

}
