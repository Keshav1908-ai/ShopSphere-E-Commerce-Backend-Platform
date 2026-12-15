package com.shopsphere.repository;

import com.shopsphere.entity.Payment;
import com.shopsphere.entity.PaymentStatus;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface PaymentRepository extends JpaRepository<Payment, Long> {

    @EntityGraph(attributePaths = {"order", "order.user"})
    Optional<Payment> findByIdempotencyKey(String idempotencyKey);

    @EntityGraph(attributePaths = {"order", "order.user"})
    Optional<Payment> findWithOrderById(Long id);

    boolean existsByOrderIdAndStatusIn(Long orderId, Collection<PaymentStatus> statuses);

    Optional<Payment> findFirstByOrderIdAndStatus(Long orderId, PaymentStatus status);

    @EntityGraph(attributePaths = "order")
    List<Payment> findByOrderIdOrderByCreatedAtDesc(Long orderId);
}
