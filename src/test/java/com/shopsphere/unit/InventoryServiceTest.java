package com.shopsphere.unit;

import com.shopsphere.cache.CatalogCacheEvictor;
import com.shopsphere.dto.inventory.StockAdjustmentRequest;
import com.shopsphere.entity.InventoryTransaction;
import com.shopsphere.entity.InventoryTransactionType;
import com.shopsphere.entity.OrderStatus;
import com.shopsphere.entity.Product;
import com.shopsphere.entity.ProductStatus;
import com.shopsphere.exception.BusinessRuleException;
import com.shopsphere.exception.InsufficientStockException;
import com.shopsphere.exception.InvalidRequestException;
import com.shopsphere.inventory.InventoryService;
import com.shopsphere.repository.InventoryTransactionRepository;
import com.shopsphere.repository.ProductRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class InventoryServiceTest {

    @Mock
    ProductRepository productRepository;
    @Mock
    InventoryTransactionRepository transactionRepository;
    @Mock
    CatalogCacheEvictor cacheEvictor;
    @InjectMocks
    InventoryService inventoryService;

    @Test
    @SuppressWarnings("unchecked")
    void reserveLocksProductsInIdOrderAndDecrementsStock() {
        Product p1 = Fixtures.product(1, "10.00", 5);
        Product p7 = Fixtures.product(7, "20.00", 3);
        when(productRepository.findAllByIdInForUpdate(anyCollection())).thenReturn(List.of(p1, p7));

        Map<Long, Integer> quantities = new LinkedHashMap<>();
        quantities.put(7L, 3);
        quantities.put(1L, 2);
        Map<Long, Product> result = inventoryService.reserveStock(quantities, "ORD-1", 99L);

        ArgumentCaptor<java.util.Collection<Long>> ids = ArgumentCaptor.forClass(java.util.Collection.class);
        verify(productRepository).findAllByIdInForUpdate(ids.capture());
        assertThat(ids.getValue()).containsExactly(1L, 7L);

        assertThat(result).containsKeys(1L, 7L);
        assertThat(p1.getStockQuantity()).isEqualTo(3);
        assertThat(p1.getSoldCount()).isEqualTo(2);
        assertThat(p7.getStockQuantity()).isZero();

        ArgumentCaptor<List<InventoryTransaction>> audit = ArgumentCaptor.forClass(List.class);
        verify(transactionRepository).saveAll(audit.capture());
        assertThat(audit.getValue()).extracting(InventoryTransaction::getQuantityChange).containsExactly(-2, -3);
        assertThat(audit.getValue()).allMatch(t -> t.getType() == InventoryTransactionType.ORDER_PLACED
                && "ORD-1".equals(t.getReference()));
        verify(cacheEvictor).evictProductsAfterCommit(anyCollection());
    }

    @Test
    void reserveFailsWithoutSideEffectsWhenStockIsInsufficient() {
        Product p = Fixtures.product(1, "10.00", 1);
        when(productRepository.findAllByIdInForUpdate(anyCollection())).thenReturn(List.of(p));

        assertThatThrownBy(() -> inventoryService.reserveStock(Map.of(1L, 2), "ORD-1", 1L))
                .isInstanceOf(InsufficientStockException.class)
                .hasMessageContaining("requested 2, available 1");
        assertThat(p.getStockQuantity()).isEqualTo(1);
        verify(transactionRepository, never()).saveAll(any());
    }

    @Test
    void reserveRejectsInactiveOrMissingProducts() {
        Product inactive = Fixtures.product(1, "10.00", 10);
        inactive.setStatus(ProductStatus.INACTIVE);
        when(productRepository.findAllByIdInForUpdate(anyCollection())).thenReturn(List.of(inactive));
        assertThatThrownBy(() -> inventoryService.reserveStock(Map.of(1L, 1), "ORD", 1L))
                .isInstanceOf(BusinessRuleException.class);

        when(productRepository.findAllByIdInForUpdate(anyCollection())).thenReturn(List.of());
        assertThatThrownBy(() -> inventoryService.reserveStock(Map.of(2L, 1), "ORD", 1L))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("no longer available");
    }

    @Test
    void releaseRestoresStockForCancelledOrder() {
        Product p = Fixtures.product(3, "5.00", 0);
        p.setSoldCount(4);
        var order = Fixtures.order(10, Fixtures.user(1), OrderStatus.CANCELLED, p, 4);
        when(productRepository.findAllByIdInForUpdate(anyCollection())).thenReturn(List.of(p));

        inventoryService.releaseStock(order, 1L);

        assertThat(p.getStockQuantity()).isEqualTo(4);
        assertThat(p.getSoldCount()).isZero();
    }

    @Test
    void adjustmentCannotDriveStockNegativeOrBeZero() {
        Product p = Fixtures.product(1, "1.00", 5);
        when(productRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(p));

        assertThatThrownBy(() -> inventoryService.adjustStock(1L, new StockAdjustmentRequest(-6, "x"), 9L))
                .isInstanceOf(InsufficientStockException.class);
        assertThatThrownBy(() -> inventoryService.adjustStock(1L, new StockAdjustmentRequest(0, "x"), 9L))
                .isInstanceOf(InvalidRequestException.class);

        when(transactionRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        var tx = inventoryService.adjustStock(1L, new StockAdjustmentRequest(-5, "Damaged"), 9L);
        assertThat(p.getStockQuantity()).isZero();
        assertThat(tx.stockAfter()).isZero();
        assertThat(tx.type()).isEqualTo(InventoryTransactionType.ADMIN_ADJUSTMENT);
        assertThat(tx.performedBy()).isEqualTo(9L);
    }
}
