package com.shopsphere.service;

import com.shopsphere.dto.common.PageResponse;
import com.shopsphere.dto.order.OrderResponse;
import com.shopsphere.dto.order.OrderSummaryResponse;
import com.shopsphere.dto.order.PlaceOrderRequest;
import com.shopsphere.entity.Order;
import com.shopsphere.entity.OrderItem;
import com.shopsphere.entity.OrderStatus;
import com.shopsphere.entity.Product;
import com.shopsphere.entity.User;
import com.shopsphere.exception.BusinessRuleException;
import com.shopsphere.exception.InvalidStateTransitionException;
import com.shopsphere.exception.ResourceNotFoundException;
import com.shopsphere.inventory.InventoryService;
import com.shopsphere.mapper.OrderMapper;
import com.shopsphere.payment.PaymentService;
import com.shopsphere.repository.CartItemRepository;
import com.shopsphere.repository.OrderRepository;
import com.shopsphere.repository.UserRepository;
import com.shopsphere.repository.projection.CartLine;
import com.shopsphere.util.OrderNumberGenerator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class OrderService {

    private static final Logger log = LoggerFactory.getLogger(OrderService.class);

    private final OrderRepository orderRepository;
    private final CartItemRepository cartItemRepository;
    private final UserRepository userRepository;
    private final InventoryService inventoryService;
    private final PaymentService paymentService;
    private final PricingService pricingService;
    private final OrderNumberGenerator orderNumberGenerator;

    public OrderService(OrderRepository orderRepository, CartItemRepository cartItemRepository,
                        UserRepository userRepository, InventoryService inventoryService,
                        PaymentService paymentService, PricingService pricingService,
                        OrderNumberGenerator orderNumberGenerator) {
        this.orderRepository = orderRepository;
        this.cartItemRepository = cartItemRepository;
        this.userRepository = userRepository;
        this.inventoryService = inventoryService;
        this.paymentService = paymentService;
        this.pricingService = pricingService;
        this.orderNumberGenerator = orderNumberGenerator;
    }

    /**
     * Checkout, as one ACID transaction:
     * <ol>
     *   <li>read the cart lines (ids and quantities only),</li>
     *   <li>lock the products and decrement stock (fails atomically if any line is short),</li>
     *   <li>create the order with price snapshots and computed totals,</li>
     *   <li>empty the cart.</li>
     * </ol>
     * Any failure rolls back every step, so stock, order and cart never disagree.
     */
    @Transactional
    public OrderResponse placeOrder(Long userId, PlaceOrderRequest request) {
        List<CartLine> lines = cartItemRepository.findCartLinesByUserId(userId);
        if (lines.isEmpty()) {
            throw new BusinessRuleException("EMPTY_CART", "Cannot place an order with an empty cart");
        }
        Map<Long, Integer> quantities = new LinkedHashMap<>();
        lines.forEach(line -> quantities.merge(line.productId(), line.quantity(), Integer::sum));

        String orderNumber = orderNumberGenerator.next();
        Map<Long, Product> products = inventoryService.reserveStock(quantities, orderNumber, userId);

        User user = userRepository.getReferenceById(userId);
        Order order = new Order();
        order.setOrderNumber(orderNumber);
        order.setUser(user);
        order.setStatus(OrderStatus.PENDING);
        order.setShippingAddress(request.shippingAddress().trim());

        BigDecimal subtotal = BigDecimal.ZERO;
        for (Map.Entry<Long, Integer> entry : quantities.entrySet()) {
            OrderItem item = OrderItem.snapshotOf(products.get(entry.getKey()), entry.getValue());
            order.addItem(item);
            subtotal = subtotal.add(item.getLineTotal());
        }
        PricingService.Pricing pricing = pricingService.price(subtotal);
        order.setSubtotal(pricing.subtotal());
        order.setTaxAmount(pricing.tax());
        order.setShippingFee(pricing.shipping());
        order.setTotalAmount(pricing.total());
        orderRepository.save(order);

        cartItemRepository.deleteAllByUserId(userId);
        log.info("User {} placed order {} ({} lines, total {})", userId, orderNumber, quantities.size(), pricing.total());
        return OrderMapper.toResponse(order);
    }

    /** Customers see only their own orders (404 otherwise, so ids of others' orders are not confirmed). */
    @Transactional(readOnly = true)
    public OrderResponse getOrder(Long orderId, Long requesterId, boolean requesterIsAdmin) {
        Order order = orderRepository.findWithItemsById(orderId)
                .filter(o -> requesterIsAdmin || o.isOwnedBy(requesterId))
                .orElseThrow(() -> new ResourceNotFoundException("Order", orderId));
        return OrderMapper.toResponse(order);
    }

    @Transactional(readOnly = true)
    public PageResponse<OrderSummaryResponse> getUserOrders(Long userId, OrderStatus status, Pageable pageable) {
        Page<OrderSummaryResponse> page = status == null
                ? orderRepository.findSummariesByUserId(userId, pageable)
                : orderRepository.findSummariesByUserIdAndStatus(userId, status, pageable);
        return PageResponse.from(page);
    }

    @Transactional(readOnly = true)
    public PageResponse<OrderSummaryResponse> getAllOrders(OrderStatus status, Pageable pageable) {
        Page<OrderSummaryResponse> page = status == null
                ? orderRepository.findAllSummaries(pageable)
                : orderRepository.findAllSummariesByStatus(status, pageable);
        return PageResponse.from(page);
    }

    /** Customer cancellation: only PENDING or CONFIRMED orders; stock is restored and any payment refunded. */
    @Transactional
    public OrderResponse cancelByCustomer(Long orderId, Long userId, String reason) {
        Order order = lockOrder(orderId);
        if (!order.isOwnedBy(userId)) {
            throw new ResourceNotFoundException("Order", orderId);
        }
        if (!order.getStatus().isCustomerCancellable()) {
            throw new InvalidStateTransitionException(
                    "Order in status " + order.getStatus() + " can no longer be cancelled by the customer");
        }
        cancel(order, userId, reason == null || reason.isBlank() ? "Cancelled by customer" : reason.trim());
        return OrderMapper.toResponse(order);
    }

    /** Admin fulfilment workflow, validated against the {@link OrderStatus} state machine. */
    @Transactional
    public OrderResponse updateStatus(Long orderId, OrderStatus target, String reason, Long adminId) {
        Order order = lockOrder(orderId);
        OrderStatus current = order.getStatus();
        if (!current.canTransitionTo(target)) {
            throw new InvalidStateTransitionException(
                    "Cannot change order status from " + current + " to " + target
                            + "; allowed: " + current.allowedTransitions());
        }
        if (target == OrderStatus.CONFIRMED && !paymentService.hasSuccessfulPayment(orderId)) {
            throw new InvalidStateTransitionException("Order cannot be confirmed before it has been paid");
        }
        if (target == OrderStatus.CANCELLED) {
            cancel(order, adminId, reason == null || reason.isBlank() ? "Cancelled by administrator" : reason.trim());
        } else {
            order.setStatus(target);
            log.info("Admin {} moved order {} from {} to {}", adminId, order.getOrderNumber(), current, target);
        }
        orderRepository.flush();
        return OrderMapper.toResponse(order);
    }

    private void cancel(Order order, Long actorId, String reason) {
        order.setStatus(OrderStatus.CANCELLED);
        order.setCancelReason(reason);
        inventoryService.releaseStock(order, actorId);
        paymentService.refundIfPaid(order, reason);
        log.info("Order {} cancelled by user {}: {}", order.getOrderNumber(), actorId, reason);
    }

    /** Row lock on the order serialises cancellation, payment completion and status changes. */
    private Order lockOrder(Long orderId) {
        return orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order", orderId));
    }
}
