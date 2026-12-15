package com.shopsphere.integration;

import com.shopsphere.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Inventory consistency under contention: many customers check out the last units of the same
 * product at the same instant, over real HTTP against real PostgreSQL.
 */
class ConcurrentCheckoutIT extends AbstractIntegrationTest {

    private static final int STOCK = 5;
    private static final int BUYERS = 25;

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void concurrentOrdersNeverOversell() throws Exception {
        String admin = adminToken();
        long productId = createProduct(admin, createCategory(admin), "Limited Edition", new BigDecimal("99.00"), STOCK);

        List<String> tokens = new ArrayList<>();
        for (int i = 0; i < BUYERS; i++) {
            String token = customerToken();
            addToCart(token, productId, 1);
            tokens.add(token);
        }

        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(BUYERS);
        List<Future<Resp>> results = new ArrayList<>();
        for (String token : tokens) {
            results.add(pool.submit(() -> {
                start.await();
                return post("/api/orders", Map.of("shippingAddress", "1 Concurrency Court, Race City"), token);
            }));
        }
        start.countDown();

        int created = 0;
        int outOfStock = 0;
        for (Future<Resp> f : results) {
            Resp r = f.get();
            if (r.status() == 201) {
                created++;
            } else if (r.status() == 409 && "INSUFFICIENT_STOCK".equals(r.errorCode())) {
                outOfStock++;
            } else {
                throw new AssertionError("Unexpected response " + r.status() + ": " + r.body());
            }
        }
        pool.shutdown();

        assertThat(created).isEqualTo(STOCK);
        assertThat(outOfStock).isEqualTo(BUYERS - STOCK);
        assertThat(jdbc.queryForObject("select stock_quantity from products where id = ?", Integer.class, productId)).isZero();
        assertThat(jdbc.queryForObject("select sold_count from products where id = ?", Integer.class, productId)).isEqualTo(STOCK);
        assertThat(jdbc.queryForObject("select coalesce(sum(quantity), 0) from order_items where product_id = ?",
                Integer.class, productId)).isEqualTo(STOCK);
        // the audit trail reconciles with the stock level
        assertThat(jdbc.queryForObject("select sum(quantity_change) from inventory_transactions where product_id = ? and type <> 'INITIAL_STOCK'",
                Integer.class, productId)).isEqualTo(-STOCK);
    }

    @Test
    void concurrentPaymentsForTheSameOrderChargeOnlyOnce() throws Exception {
        String admin = adminToken();
        long productId = createProduct(admin, createCategory(admin), "Double Pay Guard", new BigDecimal("10.00"), 10);
        String token = customerToken();
        addToCart(token, productId, 1);
        long orderId = placeOrder(token).path("id").asLong();

        int attempts = 10;
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(attempts);
        List<Future<Resp>> results = new ArrayList<>();
        for (int i = 0; i < attempts; i++) {
            results.add(pool.submit(() -> {
                start.await();
                return post("/api/payments", Map.of("orderId", orderId, "method", "CARD"), token);
            }));
        }
        start.countDown();
        int successes = 0;
        for (Future<Resp> f : results) {
            Resp r = f.get();
            if (r.status() == 201) {
                successes++;
            } else {
                assertThat(r.status()).as(r.body().toString()).isEqualTo(409);
            }
        }
        pool.shutdown();

        assertThat(successes).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from payments where order_id = ? and status = 'SUCCESS'",
                Integer.class, orderId)).isEqualTo(1);
    }
}
