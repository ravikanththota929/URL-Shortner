package com.urlshortener.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Global OpenAPI metadata. Springdoc auto-generates schemas from the
 * controllers/DTOs/Bean Validation annotations already present — this bean
 * only supplies the top-level {@code info} block. Available at
 * {@code /v3/api-docs} (JSON) and {@code /swagger-ui.html} (UI).
 */
@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI urlShortenerOpenApi() {
        return new OpenAPI().info(new Info()
                .title("URL Shortener API")
                .description("Production-quality URL Shortener prototype: URL creation/metadata/deactivation, "
                        + "public redirect, and click analytics. Management endpoints (metadata, analytics, "
                        + "deactivate) are unauthenticated in this MVP — see README security considerations.")
                .version("v1"));
    }
}
