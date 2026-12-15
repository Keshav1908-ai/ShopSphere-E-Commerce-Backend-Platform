package com.shopsphere.unit;

import com.shopsphere.dto.order.OrderResponse;
import com.shopsphere.dto.order.PlaceOrderRequest;
import com.shopsphere.entity.Order;
import com.shopsphere.entity.OrderStatus;
import com.shopsphere.entity.Product;
import com.shopsphere.entity.User;
import com.shopsphere.exception.BusinessRuleException;
import com.shopsphere.exception.InvalidStateTransitionException;
import com.shopsphere.exception.ResourceNotFoundException;
import com.shopsphere.inventory.InventoryService;
import com.shopsphere.payment.PaymentService;
import com.shopsphere.repository.CartItemRepository;
import com.shopsphere.repository.OrderRepository;
import com.shopsphere.repository.UserRepository;
import com.shopsphere.repository.projection.CartLine;
import com.shopsphere.service.OrderService;
import com.shopsphere.service.PricingService;
import com.shopsphere.util.OrderNumberGenerator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderServiceTest {

    @Mock
    OrderRepository orderRepository;
    @Mock
    CartItemRepository cartItemRepository;
    @Mock
    UserRepository userRepository;
    @Mock
    InventoryService inventoryService;
    @Mock
    PaymentService paymentService;
    @Mock
    OrderNumberGenerator orderNumberGenerator;

    OrderService orderService;
    final User user = Fixtures.user(5);

    @BeforeEach
    void setUp() {
        PricingService pricing = new PricingService(PricingServiceTest.properties("0.08", "9.99", "100.00"));
        orderService = new OrderService(orderRepository, cartItemRepository, userRepository, inventoryService,
                paymentService, pricing, orderNumberGenerator);
    }

    @Test
    void placeOrderSnapshotsPricesComputesTotalsAndClearsCart() {
        Product a = Fixtures.product(1, "40.00", 10);
        Product b = Fixtures.product(2, "15.50", 10);
        when(cartItemRepository.findCartLinesByUserId(5L)).thenReturn(List.of(new CartLine(1L, 2), new CartLine(2L, 1)));
        when(orderNumberGenerator.next()).thenReturn("ORD-20261215-ABCDEFGH");
        when(inventoryService.reserveStock(anyMap(), eq("ORD-20261215-ABCDEFGH"), eq(5L))).thenReturn(Map.of(1L, a, 2L, b));
        when(userRepository.getReferenceById(5L)).thenReturn(user);
        when(orderRepository.save(any(Order.class))).thenAnswer(inv -> inv.getArgument(0));

        OrderResponse order = orderService.placeOrder(5L, new PlaceOrderRequest("  10 Downing Street, London  "));

        assertThat(order.status()).isEqualTo(OrderStatus.PENDING);
        assertThat(order.orderNumber()).isEqualTo("ORD-20261215-ABCDEFGH");
        assertThat(order.subtotal()).isEqualByComparingTo("95.50");
        assertThat(order.taxAmount()).isEqualByComparingTo("7.64");
        assertThat(order.shippingFee()).isEqualByComparingTo("9.99");
        assertThat(order.totalAmount()).isEqualByComparingTo("113.13");
        assertThat(order.shippingAddress()).isEqualTo("10 Downing Street, London");
        assertThat(order.items()).hasSize(2);
        assertThat(order.items().get(0).lineTotal()).isEqualByComparingTo("80.00");
        verify(cartItemRepository).deleteAllByUserId(5L);
    }

    @Test
    void placeOrderWithEmptyCartFailsBeforeTouchingStock() {
        when(cartItemRepository.findCartLinesByUserId(5L)).thenReturn(List.of());
        assertThatThrownBy(() -> orderService.placeOrder(5L, new PlaceOrderRequest("somewhere long enough")))
                .isInstanceOf(BusinessRuleException.class);
        verifyNoInteractions(inventoryService);
        verify(orderRepository, never()).save(any());
    }

    @Test
    void customerCancellationRestoresStockAndRefunds() {
        Order order = Fixtures.order(9, user, OrderStatus.CONFIRMED, Fixtures.product(1, "10.00", 0), 1);
        when(orderRepository.findByIdForUpdate(9L)).thenReturn(Optional.of(order));

        OrderResponse result = orderService.cancelByCustomer(9L, 5L, null);

        assertThat(result.status()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(result.cancelReason()).isEqualTo("Cancelled by customer");
        verify(inventoryService).releaseStock(order, 5L);
        verify(paymentService).refundIfPaid(eq(order), anyString());
    }

    @Test
    void customerCannotCancelOthersOrdersOrShippedOrders() {
        Order foreign = Fixtures.order(9, Fixtures.user(77), OrderStatus.PENDING, Fixtures.product(1, "1.00", 1), 1);
        when(orderRepository.findByIdForUpdate(9L)).thenReturn(Optional.of(foreign));
        assertThatThrownBy(() -> orderService.cancelByCustomer(9L, 5L, null)).isInstanceOf(ResourceNotFoundException.class);

        Order shipped = Fixtures.order(10, user, OrderStatus.SHIPPED, Fixtures.product(1, "1.00", 1), 1);
        when(orderRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(shipped));
        assertThatThrownBy(() -> orderService.cancelByCustomer(10L, 5L, null))
                .isInstanceOf(InvalidStateTransitionException.class);
        verifyNoInteractions(inventoryService);
    }

    @Test
    void adminTransitionsFollowStateMachineAndRequirePaymentToConfirm() {
        Order order = Fixtures.order(3, user, OrderStatus.PENDING, Fixtures.product(1, "1.00", 1), 1);
        when(orderRepository.findByIdForUpdate(3L)).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> orderService.updateStatus(3L, OrderStatus.SHIPPED, null, 1L))
                .isInstanceOf(InvalidStateTransitionException.class)
                .hasMessageContaining("PENDING to SHIPPED");

        when(paymentService.hasSuccessfulPayment(3L)).thenReturn(false);
        assertThatThrownBy(() -> orderService.updateStatus(3L, OrderStatus.CONFIRMED, null, 1L))
                .hasMessageContaining("paid");

        when(paymentService.hasSuccessfulPayment(3L)).thenReturn(true);
        assertThat(orderService.updateStatus(3L, OrderStatus.CONFIRMED, null, 1L).status()).isEqualTo(OrderStatus.CONFIRMED);
        verify(inventoryService, never()).releaseStock(any(), anyLong());
    }
}
