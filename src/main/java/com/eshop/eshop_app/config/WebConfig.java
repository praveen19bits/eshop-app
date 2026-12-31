package com.eshop.eshop_app.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ApiVersionConfigurer;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Versions the API by request header. Clients that send no version get
 * {@value #DEFAULT_API_VERSION}; an unsupported version is rejected with {@code 400}.
 */
@Configuration
public class WebConfig implements WebMvcConfigurer {

	public static final String API_VERSION_HEADER = "API-Version";

	// Keep this at the first version: raising it would break clients that send no header.
	private static final String DEFAULT_API_VERSION = "1.0";

	@Override
	public void configureApiVersioning(ApiVersionConfigurer configurer) {
		configurer.useRequestHeader(API_VERSION_HEADER).setDefaultVersion(DEFAULT_API_VERSION);
	}

}
