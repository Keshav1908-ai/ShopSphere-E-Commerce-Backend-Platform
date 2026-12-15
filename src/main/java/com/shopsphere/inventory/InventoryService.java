package com.shopsphere.inventory;

import com.shopsphere.cache.CatalogCacheEvictor;
import com.shopsphere.dto.common.PageResponse;
import com.shopsphere.dto.inventory.InventoryTransactionResponse;
import com.shopsphere.dto.inventory.StockAdjustmentRequest;
import com.shopsphere.entity.InventoryTransaction;
import com.shopsphere.entity.InventoryTransactionType;
import com.shopsphere.entity.Order;
import com.shopsphere.entity.OrderItem;
import com.shopsphere.entity.Product;
import com.shopsphere.exception.BusinessRuleException;
import com.shopsphere.exception.InsufficientStockException;
import com.shopsphere.exception.InvalidRequestException;
import com.shopsphere.exception.ResourceNotFoundException;
import com.shopsphere.mapper.InventoryMapper;
import com.shopsphere.repository.InventoryTransactionRepository;
import com.shopsphere.repository.ProductRepository;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * All stock movements go through this service.
 * <p>
 * <b>Concurrency strategy - pessimistic locking.</b> Before stock is read for a decision, the
 * product rows are locked with {@code SELECT ... FOR UPDATE} in ascending id order. Concurrent
 * checkouts for the same product therefore serialise on the row lock: the second transaction
 * waits, then sees the stock already decremented by the first. Locking in a fixed order prevents
 * deadlocks between orders that share products. Pessimistic locking is preferred to optimistic
 * locking here because hot products are, by definition, highly contended, and optimistic retries
 * would waste work under exactly the load this path must handle.
 * <p>
 * The {@code CHECK (stock_quantity >= 0)} constraint is a final safety net: even a bug in this
 * class could not persist negative stock.
 */
@Service
public class InventoryService {

    private final ProductRepository productRepository;
    private final InventoryTransactionRepository transactionRepository;
    private final CatalogCacheEvictor cacheEvictor;

    public InventoryService(ProductRepository productRepository,
                            InventoryTransactionRepository transactionRepository,
                            CatalogCacheEvictor cacheEvictor) {
        this.productRepository = productRepository;
        this.transactionRepository = transactionRepository;
        this.cacheEvictor = cacheEvictor;
    }

    /**
     * Locks the products, verifies availability and decrements stock for an order.
     * Must run inside the caller's transaction so that the order and the stock change commit
     * (or roll back) together.
     *
     * @param quantities productId -> quantity
     * @return the locked, updated products keyed by id
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Map<Long, Product> reserveStock(Map<Long, Integer> quantities, String orderReference, Long userId) {
        Map<Long, Integer> ordered = new TreeMap<>(quantities);
        List<Product> locked = productRepository.findAllByIdInForUpdate(ordered.keySet());
        Map<Long, Product> byId = new LinkedHashMap<>();
        locked.forEach(p -> byId.put(p.getId(), p));

        List<InventoryTransaction> audit = new ArrayList<>();
        for (Map.Entry<Long, Integer> entry : ordered.entrySet()) {
            Product product = byId.get(entry.getKey());
            int quantity = entry.getValue();
            if (product == null || !product.isActive()) {
                throw new BusinessRuleException("PRODUCT_UNAVAILABLE",
                        "Product " + entry.getKey() + " is no longer available");
            }
            if (product.getStockQuantity() < quantity) {
                throw new InsufficientStockException(product.getSku(), quantity, product.getStockQuantity());
            }
            product.setStockQuantity(product.getStockQuantity() - quantity);
            product.setSoldCount(product.getSoldCount() + quantity);
            audit.add(InventoryTransaction.of(product, -quantity, InventoryTransactionType.ORDER_PLACED,
                    orderReference, null, userId));
        }
        transactionRepository.saveAll(audit);
        cacheEvictor.evictProductsAfterCommit(byId.keySet());
        return byId;
    }

    /** Returns the items of a cancelled order to stock. Runs in the caller's transaction. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void releaseStock(Order order, Long performedBy) {
        Map<Long, Integer> quantities = new TreeMap<>();
        for (OrderItem item : order.getItems()) {
            quantities.merge(item.getProduct().getId(), item.getQuantity(), Integer::sum);
        }
        List<Product> locked = productRepository.findAllByIdInForUpdate(quantities.keySet());
        List<InventoryTransaction> audit = new ArrayList<>();
        for (Product product : locked) {
            int quantity = quantities.get(product.getId());
            product.setStockQuantity(product.getStockQuantity() + quantity);
            product.setSoldCount(Math.max(0, product.getSoldCount() - quantity));
            audit.add(InventoryTransaction.of(product, quantity, InventoryTransactionType.ORDER_CANCELLED,
                    order.getOrderNumber(), "Order cancelled", performedBy));
        }
        transactionRepository.saveAll(audit);
        cacheEvictor.evictProductsAfterCommit(quantities.keySet());
    }

    /** Opening balance for a newly created product. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void recordInitialStock(Product product, Long adminId) {
        transactionRepository.save(InventoryTransaction.of(product, product.getStockQuantity(),
                InventoryTransactionType.INITIAL_STOCK, product.getSku(), "Initial stock", adminId));
    }

    /** Manual adjustment by an administrator (restock, damage, stock-take correction). */
    @Transactional
    public InventoryTransactionResponse adjustStock(Long productId, StockAdjustmentRequest request, Long adminId) {
        int change = request.quantityChange();
        if (change == 0) {
            throw new InvalidRequestException("quantityChange must not be zero");
        }
        Product product = productRepository.findByIdForUpdate(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Product", productId));
        int newStock = product.getStockQuantity() + change;
        if (newStock < 0) {
            throw new InsufficientStockException(product.getSku(), -change, product.getStockQuantity());
        }
        product.setStockQuantity(newStock);
        InventoryTransaction tx = transactionRepository.save(InventoryTransaction.of(product, change,
                InventoryTransactionType.ADMIN_ADJUSTMENT, "ADMIN-" + adminId, request.reason().trim(), adminId));
        cacheEvictor.evictProductsAfterCommit(List.of(productId));
        return InventoryMapper.toResponse(tx);
    }

    @Transactional(readOnly = true)
    public PageResponse<InventoryTransactionResponse> history(Long productId, Pageable pageable) {
        if (!productRepository.existsById(productId)) {
            throw new ResourceNotFoundException("Product", productId);
        }
        return PageResponse.from(transactionRepository.findByProductId(productId, pageable), InventoryMapper::toResponse);
    }
}
