package com.shopsphere.config;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springdoc.core.models.GroupedOpenApi;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Swagger UI: http://localhost:8080/swagger-ui.html
 * Click "Authorize" and paste the access token returned by /api/auth/login (without "Bearer ").
 */
@Configuration
@OpenAPIDefinition(
        info = @Info(
                title = "ShopSphere API",
                version = "1.0.0",
                description = """
                        E-commerce backend: authentication, catalogue, cart, inventory, orders, \
                        simulated payments and reviews.

                        **Authentication:** obtain a token from `POST /api/auth/login`, then use \
                        *Authorize* (Bearer JWT). Endpoints marked with a lock require it; \
                        endpoints under `/api/admin/**` and catalogue writes require the ADMIN role.

                        **Response envelope:** every response is `{ success, message, data, timestamp }`."""),
        tags = {
                @Tag(name = "Authentication", description = "Registration, login, token refresh and logout"),
                @Tag(name = "Users", description = "Profile management for the signed-in user"),
                @Tag(name = "Products", description = "Catalogue browsing (public) and management (admin)"),
                @Tag(name = "Categories", description = "Category browsing (public) and management (admin)"),
                @Tag(name = "Cart", description = "The signed-in customer's persistent shopping cart"),
                @Tag(name = "Orders", description = "Checkout, order history and cancellation"),
                @Tag(name = "Payments", description = "Simulated payment processing"),
                @Tag(name = "Reviews", description = "Product reviews and ratings"),
                @Tag(name = "Admin - Orders", description = "Order fulfilment workflow (admin)"),
                @Tag(name = "Admin - Inventory", description = "Stock adjustments and audit trail (admin)"),
                @Tag(name = "Admin - Users", description = "Account activation and deactivation (admin)")
        })
@SecurityScheme(name = OpenApiConfig.BEARER_SCHEME, type = SecuritySchemeType.HTTP, scheme = "bearer",
        bearerFormat = "JWT")
public class OpenApiConfig {

    public static final String BEARER_SCHEME = "bearerAuth";

    @Bean
    public GroupedOpenApi publicApi() {
        return GroupedOpenApi.builder().group("1-storefront")
                .pathsToMatch("/api/**").pathsToExclude("/api/admin/**").build();
    }

    @Bean
    public GroupedOpenApi adminApi() {
        return GroupedOpenApi.builder().group("2-admin").pathsToMatch("/api/admin/**").build();
    }

    @Bean
    public GroupedOpenApi allApi() {
        return GroupedOpenApi.builder().group("0-all").pathsToMatch("/api/**").build();
    }
}
