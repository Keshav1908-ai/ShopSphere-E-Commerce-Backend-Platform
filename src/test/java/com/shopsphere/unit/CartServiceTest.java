package com.shopsphere.unit;

import com.shopsphere.dto.cart.AddCartItemRequest;
import com.shopsphere.dto.cart.CartResponse;
import com.shopsphere.dto.cart.UpdateCartItemRequest;
import com.shopsphere.entity.Cart;
import com.shopsphere.entity.Product;
import com.shopsphere.entity.ProductStatus;
import com.shopsphere.exception.BusinessRuleException;
import com.shopsphere.exception.InsufficientStockException;
import com.shopsphere.exception.ResourceNotFoundException;
import com.shopsphere.repository.CartRepository;
import com.shopsphere.repository.ProductRepository;
import com.shopsphere.repository.UserRepository;
import com.shopsphere.service.CartService;
import com.shopsphere.service.PricingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CartServiceTest {

    @Mock
    CartRepository cartRepository;
    @Mock
    ProductRepository productRepository;
    @Mock
    UserRepository userRepository;

    CartService cartService;
    Cart cart;

    @BeforeEach
    void setUp() {
        cartService = new CartService(cartRepository, productRepository, userRepository,
                new PricingService(PricingServiceTest.properties("0.10", "5.00", "50.00")));
        cart = new Cart(Fixtures.user(1));
        cart.setId(1L);
        lenient().when(cartRepository.findWithItemsByUserId(1L)).thenReturn(Optional.of(cart));
        lenient().when(cartRepository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    void addingSameProductTwiceMergesQuantitiesAndPricesCart() {
        Product p = Fixtures.product(10, "12.00", 10);
        when(productRepository.findById(10L)).thenReturn(Optional.of(p));

        cartService.addItem(1L, new AddCartItemRequest(10L, 2));
        CartResponse response = cartService.addItem(1L, new AddCartItemRequest(10L, 1));

        assertThat(response.items()).hasSize(1);
        assertThat(response.totalItems()).isEqualTo(3);
        assertThat(response.subtotal()).isEqualByComparingTo("36.00");
        assertThat(response.estimatedTax()).isEqualByComparingTo("3.60");
        assertThat(response.estimatedShipping()).isEqualByComparingTo("5.00");
        assertThat(response.estimatedTotal()).isEqualByComparingTo("44.60");
        assertThat(response.checkoutReady()).isTrue();
    }

    @Test
    void rejectsQuantitiesBeyondStockOrLimit() {
        Product p = Fixtures.product(10, "1.00", 3);
        when(productRepository.findById(10L)).thenReturn(Optional.of(p));
        assertThatThrownBy(() -> cartService.addItem(1L, new AddCartItemRequest(10L, 4)))
                .isInstanceOf(InsufficientStockException.class);

        p.setStockQuantity(1_000);
        assertThatThrownBy(() -> cartService.addItem(1L, new AddCartItemRequest(10L, 101)))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("At most 100");
    }

    @Test
    void inactiveProductsCannotBeAdded() {
        Product p = Fixtures.product(10, "1.00", 3);
        p.setStatus(ProductStatus.INACTIVE);
        when(productRepository.findById(10L)).thenReturn(Optional.of(p));
        assertThatThrownBy(() -> cartService.addItem(1L, new AddCartItemRequest(10L, 1)))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void cartFlagsLinesThatBecameUnavailable() {
        Product p = Fixtures.product(10, "1.00", 5);
        cart.addItem(p, 4).setId(77L);
        p.setStockQuantity(2); // stock dropped after the item was added

        CartResponse response = cartService.getCart(1L);
        assertThat(response.items().get(0).available()).isFalse();
        assertThat(response.checkoutReady()).isFalse();

        assertThatThrownBy(() -> cartService.updateItem(1L, 77L, new UpdateCartItemRequest(3)))
                .isInstanceOf(InsufficientStockException.class);
        assertThat(cartService.updateItem(1L, 77L, new UpdateCartItemRequest(2)).items().get(0).available()).isTrue();
        assertThatThrownBy(() -> cartService.removeItem(1L, 999L)).isInstanceOf(ResourceNotFoundException.class);
    }
}
