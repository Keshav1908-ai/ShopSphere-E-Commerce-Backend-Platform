package com.shopsphere.repository;

import com.shopsphere.dto.order.OrderSummaryResponse;
import com.shopsphere.entity.Order;
import com.shopsphere.entity.OrderStatus;
import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface OrderRepository extends JpaRepository<Order, Long> {

    /** Order detail: order + items + owner in one query. */
    @EntityGraph(attributePaths = {"items", "user"})
    Optional<Order> findWithItemsById(Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "5000"))
    @Query("select o from Order o join fetch o.user where o.id = :id")
    Optional<Order> findByIdForUpdate(@Param("id") Long id);

    /**
     * Order history as a DTO projection: no entities, no item collections, one query per page.
     * Uses the composite index (user_id, created_at DESC).
     */
    @Query(value = """
            select new com.shopsphere.dto.order.OrderSummaryResponse(
                o.id, o.orderNumber, o.status, o.totalAmount, size(o.items), o.createdAt)
            from Order o
            where o.user.id = :userId
            """,
            countQuery = "select count(o) from Order o where o.user.id = :userId")
    Page<OrderSummaryResponse> findSummariesByUserId(@Param("userId") Long userId, Pageable pageable);

    @Query(value = """
            select new com.shopsphere.dto.order.OrderSummaryResponse(
                o.id, o.orderNumber, o.status, o.totalAmount, size(o.items), o.createdAt)
            from Order o
            where o.user.id = :userId and o.status = :status
            """,
            countQuery = "select count(o) from Order o where o.user.id = :userId and o.status = :status")
    Page<OrderSummaryResponse> findSummariesByUserIdAndStatus(@Param("userId") Long userId,
                                                              @Param("status") OrderStatus status,
                                                              Pageable pageable);

    @Query(value = """
            select new com.shopsphere.dto.order.OrderSummaryResponse(
                o.id, o.orderNumber, o.status, o.totalAmount, size(o.items), o.createdAt)
            from Order o
            """,
            countQuery = "select count(o) from Order o")
    Page<OrderSummaryResponse> findAllSummaries(Pageable pageable);

    @Query(value = """
            select new com.shopsphere.dto.order.OrderSummaryResponse(
                o.id, o.orderNumber, o.status, o.totalAmount, size(o.items), o.createdAt)
            from Order o
            where o.status = :status
            """,
            countQuery = "select count(o) from Order o where o.status = :status")
    Page<OrderSummaryResponse> findAllSummariesByStatus(@Param("status") OrderStatus status, Pageable pageable);
}
