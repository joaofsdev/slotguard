package com.joaofsdev.scheduling.shared.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.tags.Tag;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Swagger UI at /swagger-ui.html, with an "Authorize" button that takes a bearer token.
 *
 * <p>The tags are declared here, in order, because Swagger UI shows its sections in the order of the
 * document's tags: a first-time visitor's path (register, browse, book) first, the provider-only
 * sections last. Controllers name their tag with {@code @Tag(name = ...)}; the description lives
 * only here. OpenApiTagsIntegrationTest guards the order.
 */
@Configuration(proxyBeanMethods = false)
public class OpenApiConfig {

    private static final String BEARER = "bearer-jwt";

    @Bean
    OpenAPI slotGuardOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("SlotGuard API")
                        .version("v1")
                        .description("Scheduling for independent professionals, with conflict-free bookings."))
                .components(new Components().addSecuritySchemes(BEARER, new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP)
                        .scheme("bearer")
                        .bearerFormat("JWT")))
                .addSecurityItem(new SecurityRequirement().addList(BEARER))
                .tags(List.of(
                        tag("Authentication", "Start here: register, log in, then click Authorize."),
                        tag("Public catalogue", "A provider's offerings, no login needed."),
                        tag("Slots", "Free start times of one day, no login needed."),
                        tag("Bookings", "Book, read and cancel (customer or provider)."),
                        tag("Provider offerings", "Provider only."),
                        tag("Provider availability", "Provider only.")));
    }

    private static Tag tag(String name, String description) {
        return new Tag().name(name).description(description);
    }
}
