package com.eshop.eshop_app.config;

import java.util.concurrent.Executor;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.apache.coyote.ProtocolHandler;
import org.apache.tomcat.util.threads.ThreadPoolExecutor;
import org.springframework.boot.tomcat.TomcatWebServer;
import org.springframework.boot.web.server.context.WebServerInitializedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Publishes {@code tomcat.threads.queued}: the requests that have arrived but wait for a free
 * request thread. Tomcat's own metrics only have the busy threads and the open connections,
 * and the latter include idle ones.
 */
@Component
class TomcatQueueMetrics {

	private final MeterRegistry registry;

	TomcatQueueMetrics(MeterRegistry registry) {
		this.registry = registry;
	}

	@EventListener
	void onWebServerStarted(WebServerInitializedEvent event) {
		// The management port has a server of its own, whose event also arrives here.
		boolean applicationServer = event.getApplicationContext().getServerNamespace() == null;
		if (applicationServer && event.getWebServer() instanceof TomcatWebServer server) {
			register(server);
		}
	}

	void register(TomcatWebServer server) {
		ProtocolHandler handler = server.getTomcat().getConnector().getProtocolHandler();
		Gauge.builder("tomcat.threads.queued", handler, (source) -> queued(source.getExecutor()))
			.description("Requests that wait for a free request thread")
			.baseUnit("requests")
			.register(this.registry);
	}

	private static double queued(Executor executor) {
		// Virtual threads have no pool, so there is no queue to measure.
		return (executor instanceof ThreadPoolExecutor pool) ? pool.getQueue().size() : Double.NaN;
	}

}
