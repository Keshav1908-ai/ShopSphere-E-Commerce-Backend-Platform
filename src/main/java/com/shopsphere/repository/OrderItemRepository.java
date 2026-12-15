package com.shopsphere.repository;

import com.shopsphere.entity.OrderItem;
import com.shopsphere.entity.OrderStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OrderItemRepository extends JpaRepository<OrderItem, Long> {

    /** Review eligibility: has the user received an order containing this product? */
    @Query("""
            select count(oi) > 0 from OrderItem oi
            where oi.product.id = :productId
              and oi.order.user.id = :userId
              and oi.order.status = :status
            """)
    boolean hasPurchased(@Param("userId") Long userId,
                         @Param("productId") Long productId,
                         @Param("status") OrderStatus status);
}
