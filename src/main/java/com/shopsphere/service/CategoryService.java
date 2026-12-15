package com.shopsphere.service;

import com.shopsphere.cache.CacheNames;
import com.shopsphere.cache.CatalogCacheEvictor;
import com.shopsphere.dto.category.CategoryRequest;
import com.shopsphere.dto.category.CategoryResponse;
import com.shopsphere.entity.Category;
import com.shopsphere.exception.BusinessRuleException;
import com.shopsphere.exception.DuplicateResourceException;
import com.shopsphere.exception.ResourceNotFoundException;
import com.shopsphere.mapper.CategoryMapper;
import com.shopsphere.repository.CategoryRepository;
import com.shopsphere.repository.ProductRepository;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class CategoryService {

    private final CategoryRepository categoryRepository;
    private final ProductRepository productRepository;
    private final CatalogCacheEvictor cacheEvictor;

    public CategoryService(CategoryRepository categoryRepository, ProductRepository productRepository,
                           CatalogCacheEvictor cacheEvictor) {
        this.categoryRepository = categoryRepository;
        this.productRepository = productRepository;
        this.cacheEvictor = cacheEvictor;
    }

    @Cacheable(cacheNames = CacheNames.CATEGORIES, key = "'all'")
    @Transactional(readOnly = true)
    public List<CategoryResponse> getAll() {
        return categoryRepository.findAll(Sort.by("name")).stream().map(CategoryMapper::toResponse).toList();
    }

    @Cacheable(cacheNames = CacheNames.CATEGORY, key = "#id")
    @Transactional(readOnly = true)
    public CategoryResponse getById(Long id) {
        return CategoryMapper.toResponse(find(id));
    }

    @Transactional
    public CategoryResponse create(CategoryRequest request) {
        String name = request.name().trim();
        if (categoryRepository.existsByNameIgnoreCase(name)) {
            throw new DuplicateResourceException("Category '" + name + "' already exists");
        }
        Category category = new Category();
        category.setName(name);
        category.setDescription(request.description());
        categoryRepository.save(category);
        cacheEvictor.evictCategoriesAfterCommit();
        return CategoryMapper.toResponse(category);
    }

    @Transactional
    public CategoryResponse update(Long id, CategoryRequest request) {
        Category category = find(id);
        String name = request.name().trim();
        if (categoryRepository.existsByNameIgnoreCaseAndIdNot(name, id)) {
            throw new DuplicateResourceException("Category '" + name + "' already exists");
        }
        category.setName(name);
        category.setDescription(request.description());
        categoryRepository.flush();
        cacheEvictor.evictCategoriesAfterCommit();
        return CategoryMapper.toResponse(category);
    }

    /** A category can only be deleted when no product (active or inactive) references it. */
    @Transactional
    public void delete(Long id) {
        Category category = find(id);
        long products = productRepository.countByCategoryId(id);
        if (products > 0) {
            throw new BusinessRuleException("CATEGORY_IN_USE",
                    "Category has " + products + " product(s); reassign or remove them first");
        }
        categoryRepository.delete(category);
        cacheEvictor.evictCategoriesAfterCommit();
    }

    Category find(Long id) {
        return categoryRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Category", id));
    }
}
