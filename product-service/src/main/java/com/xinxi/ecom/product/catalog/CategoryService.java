package com.xinxi.ecom.product.catalog;

import com.xinxi.ecom.commons.event.EventTypes;
import com.xinxi.ecom.commons.event.Events;
import com.xinxi.ecom.commons.event.Topics;
import com.xinxi.ecom.commons.outbox.OutboxService;
import com.xinxi.ecom.commons.web.ApiException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Category tree and administration. Every change publishes category.updated so that the search
 * index can refresh the category name of the affected products.
 */
@Service
public class CategoryService {

    private final CategoryRepository categoryRepository;
    private final ProductRepository productRepository;
    private final OutboxService outboxService;

    public CategoryService(CategoryRepository categoryRepository, ProductRepository productRepository,
            OutboxService outboxService) {
        this.categoryRepository = categoryRepository;
        this.productRepository = productRepository;
        this.outboxService = outboxService;
    }

    /**
     * Tree of the ACTIVE categories; a category whose parent is missing or hidden becomes a root.
     */
    @Transactional(readOnly = true)
    public List<CategoryNode> listTree() {
        List<Category> active = categoryRepository.findByStatusOrderBySortOrderAscNameAsc(CategoryStatus.ACTIVE);
        Set<UUID> present = active.stream().map(Category::getId).collect(Collectors.toSet());
        Map<UUID, List<Category>> byParent = active.stream()
                .filter(category -> category.getParentId() != null)
                .collect(Collectors.groupingBy(Category::getParentId));
        List<CategoryNode> roots = new ArrayList<>();
        for (Category category : active) {
            if (category.getParentId() == null || !present.contains(category.getParentId())) {
                roots.add(node(category, byParent));
            }
        }
        return roots;
    }

    @Transactional
    public CategoryDto create(CategoryRequest request) {
        Category category = new Category();
        apply(category, request, null);
        category.setCreatedAt(Instant.now());
        category.setUpdatedAt(category.getCreatedAt());
        Category saved = categoryRepository.save(category);
        publish(saved);
        return CategoryDto.from(saved);
    }

    @Transactional
    public CategoryDto update(UUID categoryId, CategoryRequest request) {
        Category category = require(categoryId);
        apply(category, request, categoryId);
        category.setUpdatedAt(Instant.now());
        Category saved = categoryRepository.save(category);
        publish(saved);
        return CategoryDto.from(saved);
    }

    @Transactional
    public void delete(UUID categoryId) {
        Category category = require(categoryId);
        if (productRepository.countByCategoryId(categoryId) > 0) {
            throw ApiException.conflict("CATEGORY_NOT_EMPTY",
                    "Category " + categoryId + " still has products");
        }
        List<Category> children = categoryRepository.findByParentId(categoryId);
        if (!children.isEmpty()) {
            throw ApiException.conflict("CATEGORY_NOT_EMPTY",
                    "Category " + categoryId + " still has sub categories");
        }
        categoryRepository.delete(category);
    }

    private void apply(Category category, CategoryRequest request, UUID selfId) {
        if (request.parentId() != null) {
            if (request.parentId().equals(selfId)) {
                throw ApiException.badRequest("VALIDATION_ERROR", "parentId must not be the category itself");
            }
            require(request.parentId());
        }
        categoryRepository.findBySlug(request.slug())
                .filter(existing -> !existing.getId().equals(selfId))
                .ifPresent(existing -> {
                    throw ApiException.conflict("DUPLICATE_CATEGORY_SLUG",
                            "Slug " + request.slug() + " is already used");
                });
        category.setName(request.name());
        category.setSlug(request.slug());
        category.setParentId(request.parentId());
        category.setSortOrder(request.sortOrder() == null ? 0 : request.sortOrder());
        category.setStatus(CategoryStatus.from(request.status(), "status"));
    }

    private void publish(Category category) {
        outboxService.enqueue(Topics.CATALOG, EventTypes.CATEGORY_UPDATED, category.getId(),
                new Events.CategoryUpdated(category.getId(), category.getParentId(), category.getName(),
                        category.getSlug(), category.getStatus().name(), category.getSortOrder(),
                        category.getUpdatedAt()));
    }

    private Category require(UUID categoryId) {
        return categoryRepository.findById(categoryId)
                .orElseThrow(() -> ApiException.notFound("CATEGORY_NOT_FOUND",
                        "Category " + categoryId + " does not exist"));
    }

    private CategoryNode node(Category category, Map<UUID, List<Category>> byParent) {
        List<CategoryNode> children = byParent.getOrDefault(category.getId(), List.of()).stream()
                .map(child -> node(child, byParent))
                .toList();
        return new CategoryNode(category.getId(), category.getName(), category.getSlug(), category.getSortOrder(),
                children);
    }
}
