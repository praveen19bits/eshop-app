package com.eshop.eshop_app.config;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.web.method.HandlerMethod;

import static org.assertj.core.api.Assertions.assertThat;

class ApiQueryRecorderTests {

	private final SimpleMeterRegistry registry = new SimpleMeterRegistry();

	private final ApiQueryRecorder.RequestInterceptor interceptor = new ApiQueryRecorder.RequestInterceptor(
			this.registry);

	private final ApiQueryRecorder.SqlInspector inspector = new ApiQueryRecorder.SqlInspector();

	private final ApiQueryRecorder.ExecutionListener listener = new ApiQueryRecorder.ExecutionListener();

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			select p1_0.id,p1_0.sku from products p1_0 where p1_0.id=?                                       | select ... from products where id=?
			select p1_0.id from products p1_0 where p1_0.name=? order by p1_0.price desc offset ? rows       | select ... from products where name=? order by ...
			select p1_0.id from products p1_0 where p1_0.sku=? and p1_0.id<>? fetch first ? rows only        | select ... from products where sku=? and id<>?
			select count(*) from products p1_0 where p1_0.name=?                                             | select count(*) from products where name=?
			insert into products (name,id) values (?,?)                                                      | insert into products ...
			update products set name=?,version=? where id=? and version=?                                    | update products set ... where id=? and version=?
			delete from products where id=? and version=?                                                    | delete from products where id=? and version=?
			""")
	void shortensSql(String sql, String expected) {
		assertThat(ApiQueryRecorder.shorten(sql)).isEqualTo(expected);
	}

	@Test
	void recordsEveryStatementAndTheirNumberPerRequest() throws Exception {
		HandlerMethod handler = new HandlerMethod(new Api(), "findThings");

		this.interceptor.preHandle(null, null, handler);
		execute("select t1_0.id from things t1_0");
		execute("select count(*) from things t1_0");
		this.interceptor.afterCompletion(null, null, handler, null);

		assertThat(this.registry.get("api.db.query")
			.tags("operation", "findThings", "sql", "select count(*) from things")
			.timer()
			.count()).isEqualTo(1);
		assertThat(this.registry.get("api.db.requests")
			.tags("operation", "findThings", "queries", "2")
			.counter()
			.count()).isEqualTo(1);
	}

	@Test
	void ignoresStatementsOutsideOfARequest() {
		execute("select t1_0.id from things t1_0");

		assertThat(this.registry.getMeters()).isEmpty();
	}

	private void execute(String sql) {
		this.inspector.inspect(sql);
		this.listener.jdbcExecuteStatementStart();
		this.listener.jdbcExecuteStatementEnd();
	}

	static class Api {

		public void findThings() {
		}

	}

}
