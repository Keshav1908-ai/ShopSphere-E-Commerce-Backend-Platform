package com.shopsphere.unit;

import com.shopsphere.entity.Category;
import com.shopsphere.entity.Order;
import com.shopsphere.entity.OrderItem;
import com.shopsphere.entity.OrderStatus;
import com.shopsphere.entity.Product;
import com.shopsphere.entity.ProductStatus;
import com.shopsphere.entity.User;

import java.math.BigDecimal;

final class Fixtures {

    private Fixtures() {
    }

    static Product product(long id, String price, int stock) {
        Category category = new Category();
        category.setId(1L);
        category.setName("Cat");
        Product p = new Product();
        p.setId(id);
        p.setName("Product " + id);
        p.setSku("SKU-" + id);
        p.setPrice(new BigDecimal(price));
        p.setStockQuantity(stock);
        p.setStatus(ProductStatus.ACTIVE);
        p.setCategory(category);
        return p;
    }

    static User user(long id) {
        User u = new User();
        u.setId(id);
        u.setEmail("user" + id + "@example.com");
        u.setFirstName("First");
        u.setLastName("Last");
        u.setPasswordHash("$2a$10$hash");
        return u;
    }

    static Order order(long id, User owner, OrderStatus status, Product product, int quantity) {
        Order o = new Order();
        o.setId(id);
        o.setOrderNumber("ORD-TEST-" + id);
        o.setUser(owner);
        o.setStatus(status);
        o.setSubtotal(product.getPrice().multiply(BigDecimal.valueOf(quantity)));
        o.setTaxAmount(BigDecimal.ZERO);
        o.setShippingFee(BigDecimal.ZERO);
        o.setTotalAmount(o.getSubtotal());
        o.setShippingAddress("1 Test Street, Testville");
        o.addItem(OrderItem.snapshotOf(product, quantity));
        return o;
    }
}
