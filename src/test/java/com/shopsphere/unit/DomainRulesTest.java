package com.shopsphere.unit;

import com.shopsphere.cache.CacheKeys;
import com.shopsphere.dto.product.ProductFilter;
import com.shopsphere.entity.OrderStatus;
import com.shopsphere.validation.StrongPasswordValidator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import java.math.BigDecimal;

import static com.shopsphere.entity.OrderStatus.CANCELLED;
import static com.shopsphere.entity.OrderStatus.CONFIRMED;
import static com.shopsphere.entity.OrderStatus.DELIVERED;
import static com.shopsphere.entity.OrderStatus.PENDING;
import static com.shopsphere.entity.OrderStatus.PROCESSING;
import static com.shopsphere.entity.OrderStatus.SHIPPED;
import static org.assertj.core.api.Assertions.assertThat;

class DomainRulesTest {

    @Test
    void orderStateMachine() {
        assertThat(PENDING.allowedTransitions()).containsExactlyInAnyOrder(CONFIRMED, CANCELLED);
        assertThat(CONFIRMED.allowedTransitions()).containsExactlyInAnyOrder(PROCESSING, CANCELLED);
        assertThat(PROCESSING.allowedTransitions()).containsExactlyInAnyOrder(SHIPPED, CANCELLED);
        assertThat(SHIPPED.allowedTransitions()).containsExactly(DELIVERED);
        assertThat(DELIVERED.allowedTransitions()).isEmpty();
        assertThat(CANCELLED.allowedTransitions()).isEmpty();

        assertThat(PENDING.canTransitionTo(SHIPPED)).isFalse();
        assertThat(SHIPPED.canTransitionTo(CANCELLED)).as("shipped orders cannot be cancelled").isFalse();
        for (OrderStatus s : OrderStatus.values()) {
            assertThat(s.canTransitionTo(s)).as("no self transition for %s", s).isFalse();
        }
    }

    @Test
    void onlyPendingAndConfirmedAreCustomerCancellable() {
        assertThat(PENDING.isCustomerCancellable()).isTrue();
        assertThat(CONFIRMED.isCustomerCancellable()).isTrue();
        assertThat(PROCESSING.isCustomerCancellable()).isFalse();
        assertThat(SHIPPED.isCustomerCancellable()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"Str0ng!Passw0rd", "Aa1!aaaa", "C0mpl3x#Secret"})
    void acceptsStrongPasswords(String password) {
        assertThat(new StrongPasswordValidator().isValid(password, null)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"alllowercase1!", "ALLUPPERCASE1!", "NoDigits!!", "NoSpecial123", "Aa1 aaaa", "Aa1!aaa"})
    void rejectsWeakPasswords(String password) {
        assertThat(new StrongPasswordValidator().isValid(password, null)).isFalse();
    }

    @Test
    void rejectsPasswordsLongerThanBcryptLimit() {
        String tooLong = "Aa1!" + "x".repeat(70);
        assertThat(new StrongPasswordValidator().isValid(tooLong, null)).isFalse();
    }

    @Test
    void cacheKeysAreDeterministicAndNormalised() {
        ProductFilter a = new ProductFilter("  Phone ", 3L, new BigDecimal("10.00"), null);
        ProductFilter b = new ProductFilter("phone", 3L, new BigDecimal("10"), null);
        assertThat(a.cacheKey()).isEqualTo(b.cacheKey()).isEqualTo("q=phone;cat=3;min=10;max=*");

        String page = CacheKeys.page(PageRequest.of(2, 20, Sort.by(Sort.Direction.ASC, "price").and(Sort.by("id"))));
        assertThat(page).isEqualTo("p=2;s=20;sort=price:ASC,id:ASC");
    }
}
