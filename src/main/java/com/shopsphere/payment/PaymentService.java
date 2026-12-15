package com.shopsphere.payment;

import com.shopsphere.dto.payment.PaymentRequest;
import com.shopsphere.dto.payment.PaymentResponse;
import com.shopsphere.entity.Order;
import com.shopsphere.entity.OrderStatus;
import com.shopsphere.entity.Payment;
import com.shopsphere.entity.PaymentStatus;
import com.shopsphere.exception.DuplicatePaymentException;
import com.shopsphere.exception.DuplicateResourceException;
import com.shopsphere.exception.InvalidStateTransitionException;
import com.shopsphere.exception.ResourceNotFoundException;
import com.shopsphere.mapper.PaymentMapper;
import com.shopsphere.repository.OrderRepository;
import com.shopsphere.repository.PaymentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * Payment processing against a {@link PaymentGateway}.
 * <p>
 * The flow is split into three steps so that no database lock is held while the (potentially
 * slow, remote) gateway is called:
 * <ol>
 *   <li><b>Initiate</b> (transaction 1): lock the order row, validate, insert an INITIATED payment.</li>
 *   <li><b>Charge</b> (no transaction): call the gateway.</li>
 *   <li><b>Complete</b> (transaction 2): lock the order again, record SUCCESS/FAILED and confirm the
 *       order - or refund immediately if the order was cancelled while the charge was in flight.</li>
 * </ol>
 * Duplicate charging is prevented at three levels: the order row lock, an application check for
 * an INITIATED/SUCCESS payment, and the partial unique index {@code ux_payments_order_active}.
 * Clients may also send an {@code Idempotency-Key} header to retry safely: a repeated key returns
 * the original payment instead of creating a new one.
 */
@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);
    private static final EnumSet<PaymentStatus> ACTIVE_STATUSES = EnumSet.of(PaymentStatus.INITIATED, PaymentStatus.SUCCESS);

    private final PaymentRepository paymentRepository;
    private final OrderRepository orderRepository;
    private final PaymentGateway gateway;
    private final TransactionTemplate transactionTemplate;

    public PaymentService(PaymentRepository paymentRepository, OrderRepository orderRepository,
                          PaymentGateway gateway, PlatformTransactionManager transactionManager) {
        this.paymentRepository = paymentRepository;
        this.orderRepository = orderRepository;
        this.gateway = gateway;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public PaymentResponse pay(Long userId, PaymentRequest request, String idempotencyKey) {
        String key = idempotencyKey == null || idempotencyKey.isBlank() ? null : idempotencyKey.trim();
        Initiation initiation = transactionTemplate.execute(status -> initiate(userId, request, key));
        if (initiation.replay() != null) {
            log.info("Idempotent replay of payment {} for key {}", initiation.replay().id(), key);
            return initiation.replay();
        }

        SimulatedOutcome outcome = request.simulateOutcome() == null ? SimulatedOutcome.SUCCESS : request.simulateOutcome();
        PaymentGateway.GatewayResult result;
        try {
            result = gateway.charge(new PaymentGateway.ChargeRequest(
                    initiation.transactionId(), initiation.amount(), request.method(), outcome));
        } catch (RuntimeException e) {
            log.error("Payment gateway error for transaction {}", initiation.transactionId(), e);
            result = PaymentGateway.GatewayResult.failure("Payment gateway error");
        }

        PaymentGateway.GatewayResult finalResult = result;
        return transactionTemplate.execute(status -> complete(initiation.paymentId(), request.orderId(), finalResult));
    }

    private Initiation initiate(Long userId, PaymentRequest request, String key) {
        Order order = orderRepository.findByIdForUpdate(request.orderId())
                .filter(o -> o.isOwnedBy(userId))
                .orElseThrow(() -> new ResourceNotFoundException("Order", request.orderId()));

        if (key != null) {
            Optional<Payment> previous = paymentRepository.findByIdempotencyKey(key);
            if (previous.isPresent()) {
                Payment p = previous.get();
                if (!p.getOrder().getId().equals(order.getId())) {
                    throw new DuplicateResourceException("Idempotency-Key has already been used for a different order");
                }
                return Initiation.replayOf(PaymentMapper.toResponse(p));
            }
        }
        if (paymentRepository.existsByOrderIdAndStatusIn(order.getId(), ACTIVE_STATUSES)) {
            throw new DuplicatePaymentException("A payment for order " + order.getOrderNumber()
                    + " is already in progress or completed");
        }
        if (order.getStatus() != OrderStatus.PENDING) {
            throw new InvalidStateTransitionException("Order in status " + order.getStatus() + " cannot be paid");
        }

        Payment payment = new Payment();
        payment.setOrder(order);
        payment.setAmount(order.getTotalAmount());
        payment.setMethod(request.method());
        payment.setStatus(PaymentStatus.INITIATED);
        payment.setTransactionId(newTransactionId());
        payment.setIdempotencyKey(key);
        paymentRepository.saveAndFlush(payment);
        return new Initiation(payment.getId(), payment.getTransactionId(), payment.getAmount(), null);
    }

    private PaymentResponse complete(Long paymentId, Long orderId, PaymentGateway.GatewayResult result) {
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order", orderId));
        Payment payment = paymentRepository.findById(paymentId)
                .orElseThrow(() -> new ResourceNotFoundException("Payment", paymentId));

        if (!result.successful()) {
            payment.setStatus(PaymentStatus.FAILED);
            payment.setFailureReason(result.failureReason());
            log.info("Payment {} for order {} FAILED: {}", payment.getTransactionId(), order.getOrderNumber(),
                    result.failureReason());
        } else if (order.getStatus() == OrderStatus.PENDING) {
            payment.setStatus(PaymentStatus.SUCCESS);
            order.setStatus(OrderStatus.CONFIRMED);
            log.info("Payment {} for order {} SUCCEEDED; order confirmed", payment.getTransactionId(), order.getOrderNumber());
        } else {
            // The order was cancelled while the charge was in flight: give the money back.
            gateway.refund(new PaymentGateway.RefundRequest(payment.getTransactionId(), payment.getAmount(),
                    "Order " + order.getStatus() + " during payment"));
            payment.setStatus(PaymentStatus.REFUNDED);
            payment.setFailureReason("Order was " + order.getStatus() + " during payment; amount refunded");
            log.warn("Payment {} captured for {} order {}; refunded", payment.getTransactionId(), order.getStatus(),
                    order.getOrderNumber());
        }
        paymentRepository.flush();
        return PaymentMapper.toResponse(payment);
    }

    /** Called during order cancellation, inside the cancelling transaction. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void refundIfPaid(Order order, String reason) {
        paymentRepository.findFirstByOrderIdAndStatus(order.getId(), PaymentStatus.SUCCESS).ifPresent(payment -> {
            PaymentGateway.GatewayResult result = gateway.refund(
                    new PaymentGateway.RefundRequest(payment.getTransactionId(), payment.getAmount(), reason));
            if (!result.successful()) {
                throw new IllegalStateException("Refund failed for " + payment.getTransactionId() + ": " + result.failureReason());
            }
            payment.setStatus(PaymentStatus.REFUNDED);
            log.info("Payment {} refunded ({})", payment.getTransactionId(), reason);
        });
    }

    @Transactional(readOnly = true)
    public boolean hasSuccessfulPayment(Long orderId) {
        return paymentRepository.existsByOrderIdAndStatusIn(orderId, EnumSet.of(PaymentStatus.SUCCESS));
    }

    @Transactional(readOnly = true)
    public PaymentResponse getPayment(Long paymentId, Long requesterId, boolean requesterIsAdmin) {
        return paymentRepository.findWithOrderById(paymentId)
                .filter(p -> requesterIsAdmin || p.getOrder().isOwnedBy(requesterId))
                .map(PaymentMapper::toResponse)
                .orElseThrow(() -> new ResourceNotFoundException("Payment", paymentId));
    }

    @Transactional(readOnly = true)
    public List<PaymentResponse> getPaymentsForOrder(Long orderId, Long requesterId, boolean requesterIsAdmin) {
        Order order = orderRepository.findById(orderId)
                .filter(o -> requesterIsAdmin || o.isOwnedBy(requesterId))
                .orElseThrow(() -> new ResourceNotFoundException("Order", orderId));
        return paymentRepository.findByOrderIdOrderByCreatedAtDesc(order.getId()).stream()
                .map(PaymentMapper::toResponse)
                .toList();
    }

    private static String newTransactionId() {
        return "TXN-" + UUID.randomUUID().toString().replace("-", "").toUpperCase(Locale.ROOT);
    }

    private record Initiation(Long paymentId, String transactionId, java.math.BigDecimal amount, PaymentResponse replay) {
        static Initiation replayOf(PaymentResponse response) {
            return new Initiation(null, null, null, response);
        }
    }
}
