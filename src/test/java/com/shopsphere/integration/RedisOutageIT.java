package com.shopsphere.integration;

import com.shopsphere.support.AbstractIntegrationTest;
import com.shopsphere.support.EmbeddedInfrastructure;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** The API keeps working (without caching) while Redis is down. PostgreSQL stays the source of truth. */
class RedisOutageIT extends AbstractIntegrationTest {

    @Test
    void catalogueAndCheckoutKeepWorkingWithoutRedis() throws Exception {
        String admin = adminToken();
        long categoryId = createCategory(admin);
        long productId = createProduct(admin, categoryId, "Outage Proof", new BigDecimal("7.00"), 10);
        String customer = customerToken();

        EmbeddedInfrastructure.stopRedis();
        try {
            long started = System.nanoTime();
            assertThat(get("/api/products/" + productId, null).status()).isEqualTo(200);
            assertThat(get("/api/products/category/" + categoryId, null).status()).isEqualTo(200);
            assertThat(get("/api/categories", null).status()).isEqualTo(200);
            long elapsedMs = (System.nanoTime() - started) / 1_000_000;
            assertThat(elapsedMs).as("fail-fast, no waiting for timeouts").isLessThan(5_000);

            addToCart(customer, productId, 2);
            assertThat(placeOrder(customer).path("status").asText()).isEqualTo("PENDING");
            // admin write path evicts caches: failures are logged, not propagated
            Resp adjusted = post("/api/admin/inventory/products/" + productId + "/adjustments",
                    Map.of("quantityChange", 5, "reason", "Restock during outage"), admin);
            assertThat(adjusted.status()).isEqualTo(201);
        } finally {
            EmbeddedInfrastructure.startRedis();
        }
        assertThat(get("/api/products/" + productId, null).data().path("stockQuantity").asInt()).isEqualTo(13);
    }
}
