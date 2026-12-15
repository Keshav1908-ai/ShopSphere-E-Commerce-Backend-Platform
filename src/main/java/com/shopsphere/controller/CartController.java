package com.shopsphere.controller;

import com.shopsphere.config.OpenApiConfig;
import com.shopsphere.dto.cart.AddCartItemRequest;
import com.shopsphere.dto.cart.CartResponse;
import com.shopsphere.dto.cart.UpdateCartItemRequest;
import com.shopsphere.dto.common.ApiResponse;
import com.shopsphere.security.AuthenticatedUser;
import com.shopsphere.service.CartService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/cart")
@Tag(name = "Cart")
@SecurityRequirement(name = OpenApiConfig.BEARER_SCHEME)
public class CartController {

    private final CartService cartService;

    public CartController(CartService cartService) {
        this.cartService = cartService;
    }

    @GetMapping
    @Operation(summary = "Get the cart with subtotal, tax, shipping and total estimates")
    public ApiResponse<CartResponse> getCart(@AuthenticationPrincipal AuthenticatedUser user) {
        return ApiResponse.ok("Cart retrieved successfully", cartService.getCart(user.id()));
    }

    @PostMapping("/items")
    @Operation(summary = "Add a product (quantities are merged if it is already in the cart)",
            description = "409 if the resulting quantity exceeds available stock.")
    public ApiResponse<CartResponse> addItem(@AuthenticationPrincipal AuthenticatedUser user,
                                             @Valid @RequestBody AddCartItemRequest request) {
        return ApiResponse.ok("Item added to cart", cartService.addItem(user.id(), request));
    }

    @PutMapping("/items/{itemId}")
    @Operation(summary = "Change the quantity of a cart line")
    public ApiResponse<CartResponse> updateItem(@AuthenticationPrincipal AuthenticatedUser user,
                                                @PathVariable Long itemId,
                                                @Valid @RequestBody UpdateCartItemRequest request) {
        return ApiResponse.ok("Cart item updated", cartService.updateItem(user.id(), itemId, request));
    }

    @DeleteMapping("/items/{itemId}")
    @Operation(summary = "Remove a cart line")
    public ApiResponse<CartResponse> removeItem(@AuthenticationPrincipal AuthenticatedUser user,
                                                @PathVariable Long itemId) {
        return ApiResponse.ok("Item removed from cart", cartService.removeItem(user.id(), itemId));
    }

    @DeleteMapping("/clear")
    @Operation(summary = "Remove all items")
    public ApiResponse<CartResponse> clear(@AuthenticationPrincipal AuthenticatedUser user) {
        return ApiResponse.ok("Cart cleared", cartService.clear(user.id()));
    }
}
