package com.eshop.eshop_app.config;

import java.util.function.ToDoubleFunction;

import com.zaxxer.hikari.HikariDataSource;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.apache.coyote.AbstractProtocol;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.tomcat.TomcatWebServer;
import org.springframework.boot.web.server.context.WebServerInitializedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Publishes {@code app.setting}: the Tomcat and HikariCP settings that are really in use, so that
 * the dashboard can show them next to the measurements. Only those that have no metric of their
 * own; the largest sizes, for example, are already in {@code tomcat.threads.config.max}. Times
 * are in seconds.
 */
@Component
class AppSettingsMetrics {

	private final MeterRegistry registry;

	private final ObjectProvider<HikariDataSource> dataSource;

	AppSettingsMetrics(MeterRegistry registry, ObjectProvider<HikariDataSource> dataSource) {
		this.registry = registry;
		this.dataSource = dataSource;
	}

	@EventListener
	void onWebServerStarted(WebServerInitializedEvent event) {
		// The management port has a server of its own, whose event also arrives here.
		boolean applicationServer = event.getApplicationContext().getServerNamespace() == null;
		if (applicationServer && event.getWebServer() instanceof TomcatWebServer server) {
			registerTomcat(server);
		}
		if (applicationServer) {
			this.dataSource.ifAvailable(this::registerHikari);
		}
	}

	void registerTomcat(TomcatWebServer server) {
		if (server.getTomcat().getConnector().getProtocolHandler() instanceof AbstractProtocol<?> protocol) {
			register("server.tomcat.threads.min-spare", protocol, AbstractProtocol::getMinSpareThreads);
			register("server.tomcat.accept-count", protocol, AbstractProtocol::getAcceptCount);
			register("server.tomcat.connection-timeout", protocol, (source) -> source.getConnectionTimeout() / 1000.0);
			register("server.tomcat.keep-alive-timeout", protocol, (source) -> source.getKeepAliveTimeout() / 1000.0);
		}
	}

	void registerHikari(HikariDataSource pool) {
		register("spring.datasource.hikari.connection-timeout", pool,
				(source) -> source.getConnectionTimeout() / 1000.0);
		register("spring.datasource.hikari.max-lifetime", pool, (source) -> source.getMaxLifetime() / 1000.0);
	}

	private <T> void register(String property, T source, ToDoubleFunction<T> value) {
		Gauge.builder("app.setting", source, value)
			.description("Value of a setting in use, times in seconds")
			.tag("property", property)
			.register(this.registry);
	}

}
