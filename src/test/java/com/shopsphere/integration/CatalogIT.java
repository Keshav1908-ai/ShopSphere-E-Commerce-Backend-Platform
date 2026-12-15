package com.shopsphere.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.shopsphere.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Product and category management, search/filter/sort, visibility rules and Redis caching. */
class CatalogIT extends AbstractIntegrationTest {

    @Autowired
    StringRedisTemplate redis;

    @Test
    void adminCrudAndValidation() {
        String admin = adminToken();
        long categoryId = createCategory(admin);

        Map<String, Object> body = new HashMap<>(Map.of("name", "Widget", "sku", "dup-" + unique("s"),
                "price", new BigDecimal("10.00"), "categoryId", categoryId, "stockQuantity", 5));
        Resp created = post("/api/products", body, admin);
        assertThat(created.status()).isEqualTo(201);
        assertThat(created.data().path("sku").asText()).isEqualTo(body.get("sku").toString().toUpperCase());
        assertThat(created.data().path("categoryId").asLong()).isEqualTo(categoryId);
        long id = created.data().path("id").asLong();

        // duplicate SKU (case-insensitive because SKUs are normalised)
        body.put("sku", body.get("sku").toString().toLowerCase());
        assertThat(post("/api/products", body, admin).status()).isEqualTo(409);

        // invalid payload
        Resp invalid = post("/api/products", Map.of("name", "", "sku", "bad sku!", "price", -1, "categoryId", categoryId,
                "stockQuantity", -5), admin);
        assertThat(invalid.status()).isEqualTo(400);
        assertThat(invalid.data().path("fieldErrors").size()).isGreaterThanOrEqualTo(4);

        // unknown category
        body.put("sku", unique("S"));
        body.put("categoryId", 999_999);
        assertThat(post("/api/products", body, admin).status()).isEqualTo(404);

        Resp updated = put("/api/products/" + id, Map.of("name", "Widget Pro", "sku", created.data().path("sku").asText(),
                "price", new BigDecimal("12.50"), "categoryId", categoryId, "status", "ACTIVE"), admin);
        assertThat(updated.status()).isEqualTo(200);
        assertThat(updated.data().path("price").decimalValue()).isEqualByComparingTo("12.50");
        assertThat(updated.data().path("stockQuantity").asInt()).isEqualTo(5);

        // initial stock was recorded in the audit trail
        Resp history = get("/api/admin/inventory/products/" + id + "/transactions", admin);
        assertThat(history.data().path("content").get(0).path("type").asText()).isEqualTo("INITIAL_STOCK");
    }

    @Test
    void deactivatedProductsAreHiddenFromCustomersButVisibleToAdmins() {
        String admin = adminToken();
        long categoryId = createCategory(admin);
        long id = createProduct(admin, categoryId, "Hidden Gadget", new BigDecimal("5.00"), 3);

        assertThat(delete("/api/products/" + id, admin).status()).isEqualTo(200);
        assertThat(get("/api/products/" + id, null).status()).isEqualTo(404);
        assertThat(get("/api/products/" + id, customerToken()).status()).isEqualTo(404);
        Resp asAdmin = get("/api/products/" + id, admin);
        assertThat(asAdmin.status()).isEqualTo(200);
        assertThat(asAdmin.data().path("status").asText()).isEqualTo("INACTIVE");
        assertThat(get("/api/products/category/" + categoryId, null).data().path("totalElements").asInt()).isZero();
    }

    @Test
    void searchFilterSortAndPaginate() {
        String admin = adminToken();
        long categoryId = createCategory(admin);
        String marker = unique("Zephyr").replace("-", "");
        createProduct(admin, categoryId, marker + " Lamp", new BigDecimal("30.00"), 5);
        createProduct(admin, categoryId, marker + " Desk", new BigDecimal("120.00"), 5);
        createProduct(admin, categoryId, marker + " Chair", new BigDecimal("75.00"), 5);
        createProduct(admin, categoryId, "Unrelated 50% off_item", new BigDecimal("1.00"), 5);

        Resp search = get("/api/products/search?q=" + marker.toLowerCase() + "&sortBy=PRICE&direction=asc", null);
        assertThat(search.status()).isEqualTo(200);
        assertThat(names(search)).containsExactly(marker + " Lamp", marker + " Chair", marker + " Desk");

        Resp range = get("/api/products?q=" + marker + "&minPrice=50&maxPrice=100", null);
        assertThat(names(range)).containsExactly(marker + " Chair");

        Resp paged = get("/api/products/category/" + categoryId + "?size=2&page=0&sortBy=PRICE&direction=desc", null);
        assertThat(paged.data().path("totalElements").asInt()).isEqualTo(4);
        assertThat(paged.data().path("totalPages").asInt()).isEqualTo(2);
        assertThat(paged.data().path("content").size()).isEqualTo(2);

        // LIKE wildcards in user input are matched literally
        assertThat(names(get("/api/products/search?q=50%25%20off_", null))).containsExactly("Unrelated 50% off_item");

        assertThat(get("/api/products?minPrice=10&maxPrice=5", null).status()).isEqualTo(400);
        assertThat(get("/api/products?size=1000", null).status()).isEqualTo(400);
        assertThat(get("/api/products?sortBy=DROP_TABLE", null).status()).isEqualTo(400);
        assertThat(get("/api/products/category/999999", null).status()).isEqualTo(404);
    }

    @Test
    void productDetailsAreCachedAndEvictedAfterUpdate() {
        String admin = adminToken();
        long categoryId = createCategory(admin);
        long id = createProduct(admin, categoryId, "Cached Item", new BigDecimal("9.99"), 10);
        String key = "shopsphere:v1:product::" + id;

        assertThat(redis.hasKey(key)).isFalse();
        assertThat(get("/api/products/" + id, null).status()).isEqualTo(200);
        assertThat(redis.hasKey(key)).as("populated on first read (cache-aside)").isTrue();
        assertThat(redis.getExpire(key)).as("TTL applied").isPositive();

        Resp updated = put("/api/products/" + id, Map.of("name", "Cached Item v2", "sku", get("/api/products/" + id, null)
                .data().path("sku").asText(), "price", new BigDecimal("8.99"), "categoryId", categoryId, "status", "ACTIVE"), admin);
        assertThat(updated.status()).isEqualTo(200);
        assertThat(redis.hasKey(key)).as("evicted after commit").isFalse();
        assertThat(get("/api/products/" + id, null).data().path("name").asText()).isEqualTo("Cached Item v2");
    }

    @Test
    void listingsAreCachedAndClearedByCatalogChanges() {
        String admin = adminToken();
        long categoryId = createCategory(admin);
        createProduct(admin, categoryId, "Listing Item", new BigDecimal("3.00"), 10);

        assertThat(get("/api/products/category/" + categoryId, null).data().path("totalElements").asInt()).isEqualTo(1);
        assertThat(redis.keys("shopsphere:v1:categoryProducts::" + categoryId + "|*")).isNotEmpty();

        createProduct(admin, categoryId, "Listing Item 2", new BigDecimal("4.00"), 10);
        assertThat(redis.keys("shopsphere:v1:categoryProducts::" + categoryId + "|*")).isEmpty();
        assertThat(get("/api/products/category/" + categoryId, null).data().path("totalElements").asInt()).isEqualTo(2);
    }

    @Test
    void etagEnablesConditionalGets() {
        Resp first = get("/api/categories", null);
        String etag = first.raw().headers().firstValue("ETag").orElseThrow();
        Resp second = send("GET", "/api/categories", null, null, Map.of("If-None-Match", etag));
        assertThat(second.status()).isEqualTo(304);
    }

    @Test
    void categoryLifecycle() {
        String admin = adminToken();
        String name = unique("Garden");
        Resp created = post("/api/categories", Map.of("name", name), admin);
        assertThat(created.status()).isEqualTo(201);
        long id = created.data().path("id").asLong();

        assertThat(post("/api/categories", Map.of("name", name.toUpperCase()), admin).status()).isEqualTo(409);
        assertThat(put("/api/categories/" + id, Map.of("name", name + " & Patio"), admin).data().path("name").asText())
                .isEqualTo(name + " & Patio");
        assertThat(get("/api/categories", null).data().findValuesAsText("name")).contains(name + " & Patio");

        long productId = createProduct(admin, id, "Hose", new BigDecimal("15.00"), 1);
        Resp inUse = delete("/api/categories/" + id, admin);
        assertThat(inUse.status()).isEqualTo(422);
        assertThat(inUse.errorCode()).isEqualTo("CATEGORY_IN_USE");
        assertThat(productId).isPositive();

        long empty = createCategory(admin);
        assertThat(delete("/api/categories/" + empty, admin).status()).isEqualTo(200);
        assertThat(get("/api/categories/" + empty, null).status()).isEqualTo(404);
    }

    @Test
    void adminStockAdjustmentCannotMakeStockNegative() {
        String admin = adminToken();
        long id = createProduct(admin, createCategory(admin), "Adjustable", new BigDecimal("2.00"), 5);
        String path = "/api/admin/inventory/products/" + id + "/adjustments";

        Resp add = post(path, Map.of("quantityChange", 10, "reason", "Restock"), admin);
        assertThat(add.status()).isEqualTo(201);
        assertThat(add.data().path("stockAfter").asInt()).isEqualTo(15);
        assertThat(post(path, Map.of("quantityChange", -16, "reason", "Damaged"), admin).status()).isEqualTo(409);
        assertThat(post(path, Map.of("quantityChange", -15, "reason", "Damaged"), admin).status()).isEqualTo(201);
        assertThat(stockOf(id, admin)).isZero();
        assertThat(post(path, Map.of("quantityChange", 1, "reason", "x"), customerToken()).status()).isEqualTo(403);
    }

    private static List<String> names(Resp r) {
        List<String> names = new ArrayList<>();
        for (JsonNode n : r.data().path("content")) {
            names.add(n.path("name").asText());
        }
        return names;
    }
}
