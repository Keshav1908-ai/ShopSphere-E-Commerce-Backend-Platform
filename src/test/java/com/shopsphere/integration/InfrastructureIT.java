package com.shopsphere.integration;

import com.shopsphere.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** PostgreSQL connectivity, Flyway migrations, Redis connectivity and public endpoints. */
class InfrastructureIT extends AbstractIntegrationTest {

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    StringRedisTemplate redis;

    @Test
    void flywayCreatedAllTablesAndReferenceData() {
        List<String> tables = jdbc.queryForList(
                "select table_name from information_schema.tables where table_schema = 'public'", String.class);
        assertThat(tables).contains("users", "roles", "user_roles", "products", "categories", "carts", "cart_items",
                "orders", "order_items", "payments", "product_reviews", "inventory_transactions", "refresh_tokens");
        assertThat(jdbc.queryForList("select name from roles order by name", String.class))
                .containsExactly("ADMIN", "CUSTOMER");
        assertThat(jdbc.queryForObject("select count(*) from pg_extension where extname = 'pg_trgm'", Integer.class))
                .isEqualTo(1);
    }

    @Test
    void redisIsReachable() {
        redis.opsForValue().set("shopsphere:test:ping", "pong");
        assertThat(redis.opsForValue().get("shopsphere:test:ping")).isEqualTo("pong");
    }

    @Test
    void healthAndApiDocsArePublic() {
        assertThat(get("/actuator/health", null).status()).isEqualTo(200);
        Resp docs = get("/v3/api-docs/0-all", null);
        assertThat(docs.status()).isEqualTo(200);
        assertThat(docs.body().path("paths").has("/api/orders")).isTrue();
        assertThat(docs.body().path("components").path("securitySchemes").has("bearerAuth")).isTrue();
    }

    @Test
    void unknownEndpointReturnsStandardEnvelope() {
        Resp r = get("/api/does-not-exist", customerToken());
        assertThat(r.status()).isEqualTo(404);
        assertThat(r.body().path("success").asBoolean()).isFalse();
        assertThat(r.body().has("timestamp")).isTrue();
    }
}
