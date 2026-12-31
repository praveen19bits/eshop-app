package com.eshop.eshop_app.config;

import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.hibernate.SessionEventListener;
import org.hibernate.resource.jdbc.spi.StatementInspector;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Connects SQL statements to the API operation that caused them. Publishes two metrics,
 * where {@code operation} is the name of the controller method:
 * <ul>
 * <li>{@code api.db.query}: a timer per {@code operation} and {@code sql}, the shortened
 * statement</li>
 * <li>{@code api.db.requests}: the number of requests per {@code operation} and
 * {@code queries}, the number of statements that one request ran</li>
 * </ul>
 * {@code BEGIN} and {@code COMMIT} are not included, nor is waiting for a connection.
 * Statements outside an API request, or on another thread than the request, are ignored.
 */
final class ApiQueryRecorder {

	/** Requests with more statements share one tag value, so that an N+1 bug adds few series. */
	private static final int MAX_QUERIES_TAG = 20;

	// Static because Hibernate creates the listener itself, one per session.
	private static final ThreadLocal<ApiCall> CURRENT = new ThreadLocal<>();

	private static final Pattern ALIAS_PREFIX = Pattern.compile("\\b[a-z]+\\d+_\\d+\\.");

	private static final Pattern ALIAS = Pattern.compile(" [a-z]+\\d+_\\d+\\b");

	private static final Pattern SELECTED_COLUMNS = Pattern.compile("^select (?!count\\().*? from ");

	private static final Pattern INSERTED_VALUES = Pattern.compile("^(insert into \\S+).*");

	private static final Pattern CHANGED_COLUMNS = Pattern.compile(" set .*? where ");

	private static final Pattern SORTING_AND_PAGING = Pattern.compile(" order by .*");

	private static final Pattern LIMIT = Pattern.compile(" (offset|fetch first) \\?.*");

	private ApiQueryRecorder() {
	}

	/**
	 * Leaves out column lists, aliases, sorting and paging. That makes the statement readable
	 * and, because clients choose the sorting, keeps the number of different values small.
	 */
	static String shorten(String sql) {
		String result = ALIAS_PREFIX.matcher(sql).replaceAll("");
		result = ALIAS.matcher(result).replaceAll("");
		result = SELECTED_COLUMNS.matcher(result).replaceFirst("select ... from ");
		result = INSERTED_VALUES.matcher(result).replaceFirst("$1 ...");
		result = CHANGED_COLUMNS.matcher(result).replaceFirst(" set ... where ");
		result = SORTING_AND_PAGING.matcher(result).replaceFirst(" order by ...");
		return LIMIT.matcher(result).replaceFirst("");
	}

	private static final class ApiCall {

		private final MeterRegistry registry;

		private final String operation;

		private String sql = "unknown";

		private long startedAt;

		private int queries;

		ApiCall(MeterRegistry registry, String operation) {
			this.registry = registry;
			this.operation = operation;
		}

		void queryStarted() {
			this.startedAt = System.nanoTime();
		}

		void queryEnded() {
			this.queries++;
			this.registry.timer("api.db.query", "operation", this.operation, "sql", shorten(this.sql))
				.record(System.nanoTime() - this.startedAt, TimeUnit.NANOSECONDS);
		}

		void requestEnded() {
			String tag = (this.queries < MAX_QUERIES_TAG) ? String.valueOf(this.queries) : MAX_QUERIES_TAG + "+";
			this.registry.counter("api.db.requests", "operation", this.operation, "queries", tag).increment();
		}

	}

	/** Marks the start and end of an API request on the request's thread. */
	static final class RequestInterceptor implements HandlerInterceptor {

		private final MeterRegistry registry;

		RequestInterceptor(MeterRegistry registry) {
			this.registry = registry;
		}

		@Override
		public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
			if (handler instanceof HandlerMethod method) {
				CURRENT.set(new ApiCall(this.registry, method.getMethod().getName()));
			}
			return true;
		}

		@Override
		public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler,
				Exception ex) {
			ApiCall call = CURRENT.get();
			// Request threads are reused, so never leave a finished request behind.
			CURRENT.remove();
			if (call != null) {
				call.requestEnded();
			}
		}

	}

	/** Remembers the SQL, which {@link ExecutionListener} is not told. Never changes it. */
	static final class SqlInspector implements StatementInspector {

		@Override
		public String inspect(String sql) {
			ApiCall call = CURRENT.get();
			if (call != null) {
				call.sql = sql;
			}
			return sql;
		}

	}

	/** Times every statement. Public with a default constructor because Hibernate creates it. */
	public static final class ExecutionListener implements SessionEventListener {

		@Override
		public void jdbcExecuteStatementStart() {
			started();
		}

		@Override
		public void jdbcExecuteStatementEnd() {
			ended();
		}

		// A batch is one round trip to the database, so it counts as one query.
		@Override
		public void jdbcExecuteBatchStart() {
			started();
		}

		@Override
		public void jdbcExecuteBatchEnd() {
			ended();
		}

		private static void started() {
			ApiCall call = CURRENT.get();
			if (call != null) {
				call.queryStarted();
			}
		}

		private static void ended() {
			ApiCall call = CURRENT.get();
			if (call != null) {
				call.queryEnded();
			}
		}

	}

}
