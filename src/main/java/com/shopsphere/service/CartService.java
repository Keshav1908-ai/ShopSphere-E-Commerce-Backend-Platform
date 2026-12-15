package com.shopsphere.service;

import com.shopsphere.dto.cart.AddCartItemRequest;
import com.shopsphere.dto.cart.CartItemResponse;
import com.shopsphere.dto.cart.CartResponse;
import com.shopsphere.dto.cart.UpdateCartItemRequest;
import com.shopsphere.entity.Cart;
import com.shopsphere.entity.CartItem;
import com.shopsphere.entity.Product;
import com.shopsphere.entity.User;
import com.shopsphere.exception.BusinessRuleException;
import com.shopsphere.exception.InsufficientStockException;
import com.shopsphere.exception.ResourceNotFoundException;
import com.shopsphere.repository.CartRepository;
import com.shopsphere.repository.ProductRepository;
import com.shopsphere.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

/**
 * Persistent cart (PostgreSQL is the source of truth). Stock is validated when items are added
 * or changed so customers get early feedback, but it is <b>not reserved</b>: the authoritative,
 * locked stock check happens at checkout in {@code InventoryService}.
 */
@Service
public class CartService {

    private final CartRepository cartRepository;
    private final ProductRepository productRepository;
    private final UserRepository userRepository;
    private final PricingService pricingService;

    public CartService(CartRepository cartRepository, ProductRepository productRepository,
                       UserRepository userRepository, PricingService pricingService) {
        this.cartRepository = cartRepository;
        this.productRepository = productRepository;
        this.userRepository = userRepository;
        this.pricingService = pricingService;
    }

    @Transactional
    public CartResponse getCart(Long userId) {
        return toResponse(loadOrCreateCart(userId));
    }

    @Transactional
    public CartResponse addItem(Long userId, AddCartItemRequest request) {
        Cart cart = loadOrCreateCart(userId);
        Product product = productRepository.findById(request.productId())
                .filter(Product::isActive)
                .orElseThrow(() -> new ResourceNotFoundException("Product", request.productId()));

        CartItem item = cart.findItemByProductId(product.getId()).orElse(null);
        int newQuantity = (item == null ? 0 : item.getQuantity()) + request.quantity();
        validateQuantity(product, newQuantity);

        if (item == null) {
            cart.addItem(product, newQuantity);
        } else {
            item.setQuantity(newQuantity);
        }
        cartRepository.saveAndFlush(cart);
        return toResponse(cart);
    }

    @Transactional
    public CartResponse updateItem(Long userId, Long itemId, UpdateCartItemRequest request) {
        Cart cart = loadOrCreateCart(userId);
        CartItem item = cart.findItem(itemId)
                .orElseThrow(() -> new ResourceNotFoundException("Cart item", itemId));
        Product product = item.getProduct();
        if (!product.isActive()) {
            throw new BusinessRuleException("PRODUCT_UNAVAILABLE", "Product " + product.getSku() + " is no longer available");
        }
        validateQuantity(product, request.quantity());
        item.setQuantity(request.quantity());
        cartRepository.flush();
        return toResponse(cart);
    }

    @Transactional
    public CartResponse removeItem(Long userId, Long itemId) {
        Cart cart = loadOrCreateCart(userId);
        CartItem item = cart.findItem(itemId)
                .orElseThrow(() -> new ResourceNotFoundException("Cart item", itemId));
        cart.removeItem(item);
        cartRepository.flush();
        return toResponse(cart);
    }

    @Transactional
    public CartResponse clear(Long userId) {
        Cart cart = loadOrCreateCart(userId);
        cart.clear();
        cartRepository.flush();
        return toResponse(cart);
    }

    private void validateQuantity(Product product, int quantity) {
        int max = pricingService.maxQuantityPerItem();
        if (quantity > max) {
            throw new BusinessRuleException("QUANTITY_LIMIT_EXCEEDED",
                    "At most " + max + " units of a product may be ordered at once");
        }
        if (quantity > product.getStockQuantity()) {
            throw new InsufficientStockException(product.getSku(), quantity, product.getStockQuantity());
        }
    }

    /** Carts are created at registration; this fallback covers users created by other means. */
    private Cart loadOrCreateCart(Long userId) {
        return cartRepository.findWithItemsByUserId(userId).orElseGet(() -> {
            User user = userRepository.findById(userId)
                    .orElseThrow(() -> new ResourceNotFoundException("User", userId));
            return cartRepository.save(new Cart(user));
        });
    }

    CartResponse toResponse(Cart cart) {
        List<CartItemResponse> items = cart.getItems().stream().map(CartService::toItemResponse).toList();
        BigDecimal subtotal = items.stream().map(CartItemResponse::lineTotal).reduce(BigDecimal.ZERO, BigDecimal::add);
        PricingService.Pricing pricing = pricingService.price(subtotal);
        int totalItems = items.stream().mapToInt(CartItemResponse::quantity).sum();
        boolean checkoutReady = !items.isEmpty() && items.stream().allMatch(CartItemResponse::available);
        return new CartResponse(cart.getId(), items, totalItems, pricing.subtotal(), pricing.tax(),
                pricing.shipping(), pricing.total(), checkoutReady);
    }

    private static CartItemResponse toItemResponse(CartItem item) {
        Product p = item.getProduct();
        BigDecimal lineTotal = p.getPrice().multiply(BigDecimal.valueOf(item.getQuantity()));
        boolean available = p.isActive() && p.getStockQuantity() >= item.getQuantity();
        return new CartItemResponse(item.getId(), p.getId(), p.getName(), p.getSku(), p.getImageUrl(), p.getPrice(),
                item.getQuantity(), lineTotal, p.getStockQuantity(), available);
    }
}
