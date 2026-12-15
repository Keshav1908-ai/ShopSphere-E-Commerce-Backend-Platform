package com.shopsphere.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Full-stack integration tests: the real application on a random port, talking to a real
 * PostgreSQL (schema created by the Flyway migrations) and a real Redis.
 * All test classes share one Spring context and one database, so each test creates its own
 * uniquely named data.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
public abstract class AbstractIntegrationTest {

    protected static final String ADMIN_EMAIL = "admin@test.shopsphere.local";
    protected static final String ADMIN_PASSWORD = "Admin@12345";
    protected static final String PASSWORD = "Str0ng!Passw0rd";
    private static final AtomicInteger SEQUENCE = new AtomicInteger();
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    static {
        EmbeddedInfrastructure.start();
    }

    @DynamicPropertySource
    static void infrastructureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", EmbeddedInfrastructure::jdbcUrl);
        registry.add("spring.datasource.username", () -> "postgres");
        registry.add("spring.datasource.password", () -> "postgres");
        registry.add("spring.data.redis.port", EmbeddedInfrastructure::redisPort);
    }

    @LocalServerPort
    protected int port;

    @Autowired
    protected ObjectMapper objectMapper;

    // ------------------------------------------------------------------ HTTP helpers

    protected Resp get(String path, String token) {
        return send("GET", path, null, token, Map.of());
    }

    protected Resp post(String path, Object body, String token) {
        return send("POST", path, body, token, Map.of());
    }

    protected Resp put(String path, Object body, String token) {
        return send("PUT", path, body, token, Map.of());
    }

    protected Resp delete(String path, String token) {
        return send("DELETE", path, null, token, Map.of());
    }

    protected Resp send(String method, String path, Object body, String token, Map<String, String> headers) {
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                    .timeout(Duration.ofSeconds(30))
                    .header("Accept", "application/json");
            if (token != null) {
                builder.header("Authorization", "Bearer " + token);
            }
            headers.forEach(builder::header);
            if (body != null) {
                builder.header("Content-Type", "application/json")
                        .method(method, HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body)));
            } else {
                builder.method(method, HttpRequest.BodyPublishers.noBody());
            }
            HttpResponse<String> response = HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            JsonNode json = response.body() == null || response.body().isBlank()
                    ? objectMapper.nullNode() : objectMapper.readTree(response.body());
            return new Resp(response.statusCode(), json, response);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    public record Resp(int status, JsonNode body, HttpResponse<String> raw) {
        public JsonNode data() {
            return body.path("data");
        }

        public String errorCode() {
            return body.path("data").path("errorCode").asText();
        }
    }

    // ------------------------------------------------------------------ domain helpers

    protected static String unique(String prefix) {
        return prefix + "-" + SEQUENCE.incrementAndGet() + "-" + UUID.randomUUID().toString().substring(0, 8);
    }

    protected String adminToken() {
        Resp r = post("/api/auth/login", Map.of("email", ADMIN_EMAIL, "password", ADMIN_PASSWORD), null);
        assertThat(r.status()).as("admin login: %s", r.body()).isEqualTo(200);
        return r.data().path("accessToken").asText();
    }

    /** Registers a new customer and returns the auth response data. */
    protected JsonNode registerCustomer() {
        String email = unique("customer").toLowerCase() + "@example.com";
        Resp r = post("/api/auth/register", Map.of(
                "email", email, "password", PASSWORD, "firstName", "Test", "lastName", "Customer"), null);
        assertThat(r.status()).as("register: %s", r.body()).isEqualTo(201);
        return r.data();
    }

    protected String customerToken() {
        return registerCustomer().path("accessToken").asText();
    }

    protected long createCategory(String adminToken) {
        Resp r = post("/api/categories", Map.of("name", unique("Category"), "description", "Test category"), adminToken);
        assertThat(r.status()).as("create category: %s", r.body()).isEqualTo(201);
        return r.data().path("id").asLong();
    }

    protected long createProduct(String adminToken, long categoryId, String name, BigDecimal price, int stock) {
        Resp r = post("/api/products", Map.of(
                "name", name,
                "description", "Integration test product",
                "sku", unique("SKU"),
                "price", price,
                "categoryId", categoryId,
                "stockQuantity", stock), adminToken);
        assertThat(r.status()).as("create product: %s", r.body()).isEqualTo(201);
        return r.data().path("id").asLong();
    }

    protected void addToCart(String token, long productId, int quantity) {
        Resp r = post("/api/cart/items", Map.of("productId", productId, "quantity", quantity), token);
        assertThat(r.status()).as("add to cart: %s", r.body()).isEqualTo(200);
    }

    protected JsonNode placeOrder(String token) {
        Resp r = post("/api/orders", Map.of("shippingAddress", "42 Integration Test Road, Testville 10001"), token);
        assertThat(r.status()).as("place order: %s", r.body()).isEqualTo(201);
        return r.data();
    }

    protected int stockOf(long productId, String adminToken) {
        return get("/api/products/" + productId, adminToken).data().path("stockQuantity").asInt();
    }
}
