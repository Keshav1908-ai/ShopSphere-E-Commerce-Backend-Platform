package com.shopsphere.unit;

import com.shopsphere.dto.payment.PaymentRequest;
import com.shopsphere.dto.payment.PaymentResponse;
import com.shopsphere.entity.Order;
import com.shopsphere.entity.OrderStatus;
import com.shopsphere.entity.Payment;
import com.shopsphere.entity.PaymentMethod;
import com.shopsphere.entity.PaymentStatus;
import com.shopsphere.exception.DuplicatePaymentException;
import com.shopsphere.exception.DuplicateResourceException;
import com.shopsphere.exception.InvalidStateTransitionException;
import com.shopsphere.exception.ResourceNotFoundException;
import com.shopsphere.payment.PaymentGateway;
import com.shopsphere.payment.PaymentService;
import com.shopsphere.payment.SimulatedOutcome;
import com.shopsphere.payment.SimulatedPaymentGateway;
import com.shopsphere.repository.OrderRepository;
import com.shopsphere.repository.PaymentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PaymentServiceTest {

    @Mock
    PaymentRepository paymentRepository;
    @Mock
    OrderRepository orderRepository;
    @Mock
    PlatformTransactionManager transactionManager;

    PaymentGateway gateway;
    PaymentService service;
    Order order;
    final AtomicReference<Payment> saved = new AtomicReference<>();

    @BeforeEach
    void setUp() {
        gateway = spy(new SimulatedPaymentGateway());
        service = new PaymentService(paymentRepository, orderRepository, gateway, transactionManager);
        order = Fixtures.order(1, Fixtures.user(5), OrderStatus.PENDING, Fixtures.product(1, "50.00", 1), 2);
        lenient().when(orderRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(order));
        lenient().when(paymentRepository.saveAndFlush(any(Payment.class))).thenAnswer(inv -> {
            Payment p = inv.getArgument(0);
            p.setId(100L);
            saved.set(p);
            return p;
        });
        lenient().when(paymentRepository.findById(100L)).thenAnswer(inv -> Optional.ofNullable(saved.get()));
    }

    @Test
    void successfulPaymentConfirmsOrder() {
        PaymentResponse r = service.pay(5L, new PaymentRequest(1L, PaymentMethod.CARD, null), null);

        assertThat(r.status()).isEqualTo(PaymentStatus.SUCCESS);
        assertThat(r.amount()).isEqualByComparingTo("100.00");
        assertThat(r.transactionId()).startsWith("TXN-");
        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
    }

    @Test
    void declinedPaymentLeavesOrderPending() {
        PaymentResponse r = service.pay(5L, new PaymentRequest(1L, PaymentMethod.UPI, SimulatedOutcome.FAILURE), null);

        assertThat(r.status()).isEqualTo(PaymentStatus.FAILED);
        assertThat(r.failureReason()).contains("declined");
        assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING);
    }

    @Test
    void gatewayExceptionIsRecordedAsFailure() {
        doThrow(new RuntimeException("connection reset")).when(gateway).charge(any());
        PaymentResponse r = service.pay(5L, new PaymentRequest(1L, PaymentMethod.CARD, null), null);
        assertThat(r.status()).isEqualTo(PaymentStatus.FAILED);
        assertThat(r.failureReason()).isEqualTo("Payment gateway error");
    }

    @Test
    void secondPaymentForSameOrderIsRejected() {
        when(paymentRepository.existsByOrderIdAndStatusIn(anyLong(), anyCollection())).thenReturn(true);
        assertThatThrownBy(() -> service.pay(5L, new PaymentRequest(1L, PaymentMethod.CARD, null), null))
                .isInstanceOf(DuplicatePaymentException.class);
        verify(gateway, never()).charge(any());
    }

    @Test
    void cannotPayNonPendingOrOthersOrders() {
        order.setStatus(OrderStatus.CANCELLED);
        assertThatThrownBy(() -> service.pay(5L, new PaymentRequest(1L, PaymentMethod.CARD, null), null))
                .isInstanceOf(InvalidStateTransitionException.class);
        assertThatThrownBy(() -> service.pay(6L, new PaymentRequest(1L, PaymentMethod.CARD, null), null))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void idempotencyKeyReplaysOriginalPayment() {
        Payment previous = new Payment();
        previous.setId(55L);
        previous.setOrder(order);
        previous.setStatus(PaymentStatus.SUCCESS);
        previous.setMethod(PaymentMethod.CARD);
        previous.setTransactionId("TXN-ORIGINAL");
        previous.setAmount(order.getTotalAmount());
        when(paymentRepository.findByIdempotencyKey("key-1")).thenReturn(Optional.of(previous));

        PaymentResponse r = service.pay(5L, new PaymentRequest(1L, PaymentMethod.CARD, null), "key-1");
        assertThat(r.id()).isEqualTo(55L);
        assertThat(r.transactionId()).isEqualTo("TXN-ORIGINAL");
        verify(gateway, never()).charge(any());
    }

    @Test
    void idempotencyKeyCannotBeReusedForAnotherOrder() {
        Payment previous = new Payment();
        previous.setOrder(Fixtures.order(2, Fixtures.user(5), OrderStatus.CONFIRMED, Fixtures.product(1, "1.00", 1), 1));
        when(paymentRepository.findByIdempotencyKey("key-1")).thenReturn(Optional.of(previous));
        assertThatThrownBy(() -> service.pay(5L, new PaymentRequest(1L, PaymentMethod.CARD, null), "key-1"))
                .isInstanceOf(DuplicateResourceException.class);
    }

    @Test
    void chargeCompletingAfterCancellationIsRefunded() {
        // the order gets cancelled while the gateway call is in flight
        doAnswer(inv -> {
            order.setStatus(OrderStatus.CANCELLED);
            return PaymentGateway.GatewayResult.success();
        }).when(gateway).charge(any());
        PaymentResponse r = service.pay(5L, new PaymentRequest(1L, PaymentMethod.CARD, null), null);
        assertThat(r.status()).isEqualTo(PaymentStatus.REFUNDED);
        verify(gateway).refund(any());
    }

    @Test
    void refundIfPaidMarksSuccessfulPaymentRefunded() {
        Payment p = new Payment();
        p.setStatus(PaymentStatus.SUCCESS);
        p.setTransactionId("TXN-1");
        p.setAmount(order.getTotalAmount());
        when(paymentRepository.findFirstByOrderIdAndStatus(1L, PaymentStatus.SUCCESS)).thenReturn(Optional.of(p));

        service.refundIfPaid(order, "Cancelled");
        assertThat(p.getStatus()).isEqualTo(PaymentStatus.REFUNDED);
    }
}
