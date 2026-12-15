package com.shopsphere.repository;

import com.shopsphere.entity.CartItem;
import com.shopsphere.repository.projection.CartLine;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface CartItemRepository extends JpaRepository<CartItem, Long> {

    /**
     * Lightweight projection (product id + quantity) used at checkout. It deliberately does not
     * load Product entities: the products are loaded afterwards under a row lock, so the
     * persistence context never holds a stale, unlocked copy of the stock level.
     */
    @Query("""
            select new com.shopsphere.repository.projection.CartLine(i.product.id, i.quantity)
            from CartItem i
            where i.cart.user.id = :userId
            """)
    List<CartLine> findCartLinesByUserId(@Param("userId") Long userId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from CartItem i where i.cart.id in (select c.id from Cart c where c.user.id = :userId)")
    int deleteAllByUserId(@Param("userId") Long userId);
}
