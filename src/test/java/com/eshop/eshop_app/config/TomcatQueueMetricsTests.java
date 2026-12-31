package com.eshop.eshop_app.config;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import jakarta.servlet.GenericServlet;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import org.apache.coyote.AbstractProtocol;
import org.junit.jupiter.api.Test;
import org.springframework.boot.tomcat.TomcatWebServer;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

class TomcatQueueMetricsTests {

	private final SimpleMeterRegistry registry = new SimpleMeterRegistry();

	@Test
	void countsRequestsThatWaitForAThread() {
		CountDownLatch release = new CountDownLatch(1);
		TomcatWebServer server = startServerWithOneThread(release);
		try (HttpClient client = HttpClient.newHttpClient()) {
			new TomcatQueueMetrics(this.registry).register(server);
			assertThat(queued()).isZero();

			HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + server.getPort())).build();
			for (int i = 0; i < 3; i++) {
				client.sendAsync(request, BodyHandlers.discarding());
			}

			// One request occupies the only thread, the other two wait.
			await().atMost(Duration.ofSeconds(5)).until(() -> queued() == 2);

			release.countDown();
			await().atMost(Duration.ofSeconds(5)).until(() -> queued() == 0);
		}
		finally {
			release.countDown();
			server.stop();
			server.destroy();
		}
	}

	private double queued() {
		return this.registry.get("tomcat.threads.queued").gauge().value();
	}

	private static TomcatWebServer startServerWithOneThread(CountDownLatch release) {
		TomcatServletWebServerFactory factory = new TomcatServletWebServerFactory(0);
		factory.addConnectorCustomizers((connector) -> {
			AbstractProtocol<?> protocol = (AbstractProtocol<?>) connector.getProtocolHandler();
			protocol.setMinSpareThreads(1);
			protocol.setMaxThreads(1);
		});
		TomcatWebServer server = (TomcatWebServer) factory
			.getWebServer((context) -> context.addServlet("blocking", new BlockingServlet(release)).addMapping("/"));
		server.start();
		return server;
	}

	private static final class BlockingServlet extends GenericServlet {

		private final transient CountDownLatch release;

		BlockingServlet(CountDownLatch release) {
			this.release = release;
		}

		@Override
		public void service(ServletRequest request, ServletResponse response) {
			try {
				this.release.await();
			}
			catch (InterruptedException ex) {
				Thread.currentThread().interrupt();
			}
		}

	}

}
