package com.eshop.eshop_app.config;

import com.zaxxer.hikari.HikariDataSource;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.apache.coyote.AbstractProtocol;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.boot.tomcat.TomcatWebServer;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;

import static org.assertj.core.api.Assertions.assertThat;

class AppSettingsMetricsTests {

	private final SimpleMeterRegistry registry = new SimpleMeterRegistry();

	private final AppSettingsMetrics metrics = new AppSettingsMetrics(this.registry,
			new StaticListableBeanFactory().getBeanProvider(HikariDataSource.class));

	@Test
	void publishesTomcatSettings() {
		TomcatServletWebServerFactory factory = new TomcatServletWebServerFactory(0);
		factory.addConnectorCustomizers((connector) -> {
			AbstractProtocol<?> protocol = (AbstractProtocol<?>) connector.getProtocolHandler();
			protocol.setMinSpareThreads(3);
			protocol.setAcceptCount(7);
			protocol.setConnectionTimeout(5000);
			protocol.setKeepAliveTimeout(60000);
		});
		TomcatWebServer server = (TomcatWebServer) factory.getWebServer();
		// Before the start, the server does not hold its real connector yet.
		server.start();
		try {
			this.metrics.registerTomcat(server);

			assertThat(setting("server.tomcat.threads.min-spare")).isEqualTo(3);
			assertThat(setting("server.tomcat.accept-count")).isEqualTo(7);
			assertThat(setting("server.tomcat.connection-timeout")).isEqualTo(5);
			assertThat(setting("server.tomcat.keep-alive-timeout")).isEqualTo(60);
		}
		finally {
			server.stop();
			server.destroy();
		}
	}

	@Test
	void publishesHikariSettings() {
		// Never connects: the pool is only created by the first getConnection().
		try (HikariDataSource pool = new HikariDataSource()) {
			pool.setConnectionTimeout(4000);
			pool.setMaxLifetime(900000);

			this.metrics.registerHikari(pool);

			assertThat(setting("spring.datasource.hikari.connection-timeout")).isEqualTo(4);
			assertThat(setting("spring.datasource.hikari.max-lifetime")).isEqualTo(900);
		}
	}

	private double setting(String property) {
		return this.registry.get("app.setting").tag("property", property).gauge().value();
	}

}
