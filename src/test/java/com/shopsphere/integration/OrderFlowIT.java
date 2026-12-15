package com.shopsphere.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.shopsphere.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Cart → order → payment → fulfilment → review, including the failure paths. */
class OrderFlowIT extends AbstractIntegrationTest {

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void cartOperationsAndTotals() {
        String admin = adminToken();
        long category = createCategory(admin);
        long cheap = createProduct(admin, category, "Pen", new BigDecimal("2.50"), 10);
        long pricey = createProduct(admin, category, "Fountain Pen", new BigDecimal("60.00"), 3);
        String token = customerToken();

        assertThat(get("/api/cart", token).data().path("items").size()).isZero();
        addToCart(token, cheap, 2);
        addToCart(token, cheap, 1); // merged into the same line
        Resp cart = get("/api/cart", token);
        assertThat(cart.data().path("items").size()).isEqualTo(1);
        assertThat(cart.data().path("items").get(0).path("quantity").asInt()).isEqualTo(3);
        assertThat(cart.data().path("subtotal").decimalValue()).isEqualByComparingTo("7.50");
        assertThat(cart.data().path("estimatedTax").decimalValue()).isEqualByComparingTo("0.60");
        assertThat(cart.data().path("estimatedShipping").decimalValue()).isEqualByComparingTo("9.99");
        assertThat(cart.data().path("estimatedTotal").decimalValue()).isEqualByComparingTo("18.09");

        addToCart(token, pricey, 2); // subtotal 127.50 -> free shipping
        cart = get("/api/cart", token);
        assertThat(cart.data().path("estimatedShipping").decimalValue()).isEqualByComparingTo("0.00");

        Resp tooMany = post("/api/cart/items", Map.of("productId", pricey, "quantity", 2), token);
        assertThat(tooMany.status()).isEqualTo(409);
        assertThat(tooMany.errorCode()).isEqualTo("INSUFFICIENT_STOCK");
        assertThat(post("/api/cart/items", Map.of("productId", cheap, "quantity", 0), token).status()).isEqualTo(400);
        assertThat(post("/api/cart/items", Map.of("productId", 9_999_999, "quantity", 1), token).status()).isEqualTo(404);

        long lineId = cart.data().path("items").get(0).path("id").asLong();
        assertThat(put("/api/cart/items/" + lineId, Map.of("quantity", 5), token).data().path("totalItems").asInt()).isEqualTo(7);
        assertThat(delete("/api/cart/items/" + lineId, token).data().path("items").size()).isEqualTo(1);

        // another customer cannot touch this cart line
        long otherLine = get("/api/cart", token).data().path("items").get(0).path("id").asLong();
        assertThat(delete("/api/cart/items/" + otherLine, customerToken()).status()).isEqualTo(404);

        assertThat(delete("/api/cart/clear", token).data().path("items").size()).isZero();
        Resp empty = post("/api/orders", Map.of("shippingAddress", "1 Empty Cart Street, Nowhere"), token);
        assertThat(empty.status()).isEqualTo(422);
        assertThat(empty.errorCode()).isEqualTo("EMPTY_CART");
    }

    @Test
    void fullOrderLifecycleWithPaymentFulfilmentAndReview() {
        String admin = adminToken();
        long category = createCategory(admin);
        long productId = createProduct(admin, category, "Headphones", new BigDecimal("40.00"), 10);
        JsonNode customer = registerCustomer();
        String token = customer.path("accessToken").asText();

        addToCart(token, productId, 3);
        JsonNode order = placeOrder(token);
        long orderId = order.path("id").asLong();
        assertThat(order.path("status").asText()).isEqualTo("PENDING");
        assertThat(order.path("orderNumber").asText()).startsWith("ORD-");
        assertThat(order.path("subtotal").decimalValue()).isEqualByComparingTo("120.00");
        assertThat(order.path("taxAmount").decimalValue()).isEqualByComparingTo("9.60");
        assertThat(order.path("shippingFee").decimalValue()).isEqualByComparingTo("0.00");
        assertThat(order.path("totalAmount").decimalValue()).isEqualByComparingTo("129.60");
        assertThat(order.path("items").get(0).path("unitPrice").decimalValue()).isEqualByComparingTo("40.00");

        // stock decremented, cart emptied, audit trail written
        assertThat(stockOf(productId, admin)).isEqualTo(7);
        assertThat(get("/api/cart", token).data().path("items").size()).isZero();
        assertThat(jdbc.queryForObject("select count(*) from inventory_transactions where product_id = ? and type = 'ORDER_PLACED'",
                Integer.class, productId)).isEqualTo(1);

        // the price snapshot is unaffected by later price changes
        String sku = get("/api/products/" + productId, admin).data().path("sku").asText();
        put("/api/products/" + productId, Map.of("name", "Headphones", "sku", sku, "price", new BigDecimal("99.00"),
                "categoryId", category, "status", "ACTIVE"), admin);
        assertThat(get("/api/orders/" + orderId, token).data().path("items").get(0).path("unitPrice").decimalValue())
                .isEqualByComparingTo("40.00");

        // other customers cannot see the order
        assertThat(get("/api/orders/" + orderId, customerToken()).status()).isEqualTo(404);
        assertThat(get("/api/orders/" + orderId, admin).status()).isEqualTo(200);

        // cannot ship an unpaid order / cannot confirm without payment
        assertThat(put("/api/admin/orders/" + orderId + "/status", Map.of("status", "SHIPPED"), admin).status()).isEqualTo(409);
        assertThat(put("/api/admin/orders/" + orderId + "/status", Map.of("status", "CONFIRMED"), admin).status()).isEqualTo(409);

        // declined payment leaves the order PENDING
        Resp declined = post("/api/payments", Map.of("orderId", orderId, "method", "CARD", "simulateOutcome", "FAILURE"), token);
        assertThat(declined.status()).isEqualTo(200);
        assertThat(declined.data().path("status").asText()).isEqualTo("FAILED");
        assertThat(get("/api/orders/" + orderId, token).data().path("status").asText()).isEqualTo("PENDING");

        // successful payment confirms the order; an idempotent retry returns the same payment
        Map<String, String> idem = Map.of("Idempotency-Key", unique("pay"));
        Resp paid = send("POST", "/api/payments", Map.of("orderId", orderId, "method", "UPI"), token, idem);
        assertThat(paid.status()).isEqualTo(201);
        assertThat(paid.data().path("status").asText()).isEqualTo("SUCCESS");
        assertThat(paid.data().path("transactionId").asText()).startsWith("TXN-");
        assertThat(paid.data().path("amount").decimalValue()).isEqualByComparingTo("129.60");
        Resp replay = send("POST", "/api/payments", Map.of("orderId", orderId, "method", "UPI"), token, idem);
        assertThat(replay.data().path("id").asLong()).isEqualTo(paid.data().path("id").asLong());
        // a new payment attempt without the key is a duplicate
        Resp duplicate = post("/api/payments", Map.of("orderId", orderId, "method", "CARD"), token);
        assertThat(duplicate.status()).isEqualTo(409);
        assertThat(duplicate.errorCode()).isEqualTo("DUPLICATE_PAYMENT");
        assertThat(get("/api/orders/" + orderId, token).data().path("status").asText()).isEqualTo("CONFIRMED");
        assertThat(get("/api/payments/order/" + orderId, token).data().size()).isEqualTo(2);

        // review before delivery is not allowed
        Resp early = post("/api/products/" + productId + "/reviews", Map.of("rating", 5), token);
        assertThat(early.status()).isEqualTo(422);
        assertThat(early.errorCode()).isEqualTo("REVIEW_NOT_ELIGIBLE");

        // fulfilment workflow; invalid jumps are rejected
        assertThat(put("/api/admin/orders/" + orderId + "/status", Map.of("status", "DELIVERED"), admin).status()).isEqualTo(409);
        for (String status : new String[]{"PROCESSING", "SHIPPED", "DELIVERED"}) {
            Resp r = put("/api/admin/orders/" + orderId + "/status", Map.of("status", status), admin);
            assertThat(r.status()).as(status).isEqualTo(200);
            assertThat(r.data().path("status").asText()).isEqualTo(status);
        }
        Resp lateCancel = put("/api/orders/" + orderId + "/cancel", Map.of(), token);
        assertThat(lateCancel.status()).isEqualTo(409);
        assertThat(lateCancel.errorCode()).isEqualTo("INVALID_STATE_TRANSITION");

        // reviews and ratings
        Resp review = post("/api/products/" + productId + "/reviews",
                Map.of("rating", 4, "title", "Good", "comment", "Nice sound"), token);
        assertThat(review.status()).isEqualTo(201);
        assertThat(review.data().path("reviewerName").asText()).isEqualTo("Test C.");
        assertThat(post("/api/products/" + productId + "/reviews", Map.of("rating", 5), token).status()).isEqualTo(409);
        assertThat(get("/api/products/" + productId, null).data().path("averageRating").decimalValue()).isEqualByComparingTo("4.00");

        long reviewId = review.data().path("id").asLong();
        assertThat(put("/api/reviews/" + reviewId, Map.of("rating", 2), token).data().path("rating").asInt()).isEqualTo(2);
        assertThat(put("/api/reviews/" + reviewId, Map.of("rating", 6), token).status()).isEqualTo(400);
        assertThat(put("/api/reviews/" + reviewId, Map.of("rating", 1), customerToken()).status()).isEqualTo(404);
        JsonNode product = get("/api/products/" + productId, null).data();
        assertThat(product.path("averageRating").decimalValue()).isEqualByComparingTo("2.00");
        assertThat(product.path("reviewCount").asInt()).isEqualTo(1);
        assertThat(get("/api/products/" + productId + "/reviews", null).data().path("totalElements").asInt()).isEqualTo(1);

        assertThat(delete("/api/reviews/" + reviewId, token).status()).isEqualTo(200);
        assertThat(get("/api/products/" + productId, null).data().path("reviewCount").asInt()).isZero();

        // order history
        Resp history = get("/api/orders/history", token);
        assertThat(history.data().path("content").get(0).path("orderNumber").asText()).isEqualTo(order.path("orderNumber").asText());
        assertThat(history.data().path("content").get(0).path("itemCount").asInt()).isEqualTo(1);
    }

    @Test
    void cancellationRestoresStockAndRefundsPayment() {
        String admin = adminToken();
        long productId = createProduct(admin, createCategory(admin), "Kettle", new BigDecimal("25.00"), 5);
        String token = customerToken();

        addToCart(token, productId, 2);
        long orderId = placeOrder(token).path("id").asLong();
        Resp paid = post("/api/payments", Map.of("orderId", orderId, "method", "CARD"), token);
        assertThat(paid.data().path("status").asText()).isEqualTo("SUCCESS");
        assertThat(stockOf(productId, admin)).isEqualTo(3);

        assertThat(put("/api/orders/" + orderId + "/cancel", Map.of(), customerToken()).status()).isEqualTo(404);
        Resp cancelled = put("/api/orders/" + orderId + "/cancel", Map.of("reason", "Changed my mind"), token);
        assertThat(cancelled.status()).isEqualTo(200);
        assertThat(cancelled.data().path("status").asText()).isEqualTo("CANCELLED");
        assertThat(cancelled.data().path("cancelReason").asText()).isEqualTo("Changed my mind");

        assertThat(stockOf(productId, admin)).isEqualTo(5);
        assertThat(get("/api/payments/" + paid.data().path("id").asLong(), token).data().path("status").asText())
                .isEqualTo("REFUNDED");
        assertThat(jdbc.queryForObject("select count(*) from inventory_transactions where product_id = ? and type = 'ORDER_CANCELLED'",
                Integer.class, productId)).isEqualTo(1);

        // cancelled orders cannot be paid or cancelled again
        assertThat(post("/api/payments", Map.of("orderId", orderId, "method", "CARD"), token).status()).isEqualTo(409);
        assertThat(put("/api/orders/" + orderId + "/cancel", Map.of(), token).status()).isEqualTo(409);
    }

    @Test
    void checkoutFailsAtomicallyWhenStockRunsOutAfterItWasAddedToCart() {
        String admin = adminToken();
        long category = createCategory(admin);
        long plenty = createProduct(admin, category, "Plenty", new BigDecimal("1.00"), 100);
        long scarce = createProduct(admin, category, "Scarce", new BigDecimal("1.00"), 2);
        String token = customerToken();
        addToCart(token, plenty, 5);
        addToCart(token, scarce, 2);

        // stock is reduced by an administrator after the item was added to the cart
        post("/api/admin/inventory/products/" + scarce + "/adjustments", Map.of("quantityChange", -1, "reason", "Damaged"), admin);

        Resp r = post("/api/orders", Map.of("shippingAddress", "9 Atomicity Avenue, Rollback City"), token);
        assertThat(r.status()).isEqualTo(409);
        assertThat(r.errorCode()).isEqualTo("INSUFFICIENT_STOCK");
        // nothing was changed: the other line's stock is intact and the cart still holds both lines
        assertThat(stockOf(plenty, admin)).isEqualTo(100);
        assertThat(get("/api/cart", token).data().path("items").size()).isEqualTo(2);
        assertThat(get("/api/cart", token).data().path("checkoutReady").asBoolean()).isFalse();
    }

    @Test
    void adminCancellationAfterProcessingAlsoRestoresStock() {
        String admin = adminToken();
        long productId = createProduct(admin, createCategory(admin), "Toaster", new BigDecimal("30.00"), 4);
        String token = customerToken();
        addToCart(token, productId, 4);
        long orderId = placeOrder(token).path("id").asLong();
        post("/api/payments", Map.of("orderId", orderId, "method", "WALLET"), token);
        put("/api/admin/orders/" + orderId + "/status", Map.of("status", "PROCESSING"), admin);
        assertThat(stockOf(productId, admin)).isZero();

        assertThat(put("/api/orders/" + orderId + "/cancel", Map.of(), token).status())
                .as("customers cannot cancel once processing").isEqualTo(409);
        Resp r = put("/api/admin/orders/" + orderId + "/status", Map.of("status", "CANCELLED", "reason", "Out of packaging"), admin);
        assertThat(r.status()).isEqualTo(200);
        assertThat(stockOf(productId, admin)).isEqualTo(4);

        assertThat(get("/api/orders?status=CANCELLED", admin).data().path("totalElements").asInt()).isPositive();
    }
}
