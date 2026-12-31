package com.eshop.eshop_app.config;

import io.micrometer.core.instrument.MeterRegistry;
import org.hibernate.cfg.AvailableSettings;
import org.springframework.boot.hibernate.autoconfigure.HibernatePropertiesCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.handler.MappedInterceptor;

/** Measures which SQL statements each API operation runs, see {@link ApiQueryRecorder}. */
@Configuration
public class ApiQueryMetricsConfig {

	@Bean
	MappedInterceptor apiQueryInterceptor(MeterRegistry registry) {
		return new MappedInterceptor(new String[] { "/api/**" }, new ApiQueryRecorder.RequestInterceptor(registry));
	}

	@Bean
	HibernatePropertiesCustomizer apiQueryHibernateCustomizer() {
		return (properties) -> {
			properties.put(AvailableSettings.STATEMENT_INSPECTOR, new ApiQueryRecorder.SqlInspector());
			properties.put(AvailableSettings.AUTO_SESSION_EVENTS_LISTENER,
					ApiQueryRecorder.ExecutionListener.class.getName());
		};
	}

}
