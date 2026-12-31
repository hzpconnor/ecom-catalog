package com.xinxi.ecom.product.catalog;

import com.xinxi.ecom.commons.event.EventTypes;
import com.xinxi.ecom.commons.event.Events;
import com.xinxi.ecom.commons.event.Topics;
import com.xinxi.ecom.commons.outbox.OutboxService;
import com.xinxi.ecom.commons.web.ApiException;
import com.xinxi.ecom.commons.web.PageResponse;
import com.xinxi.ecom.product.search.ProductSearchIndex;
import com.xinxi.ecom.product.search.SearchHits;
import com.xinxi.ecom.product.support.ImageUrls;
import com.xinxi.ecom.product.support.PageRequests;
import com.xinxi.ecom.product.support.SpecsJson;
import jakarta.persistence.criteria.Predicate;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Products, SKUs and the public catalogue views. Every write publishes a catalogue event in the same
 * transaction; the search index is refreshed by the event listener. The catalogue listings query the
 * index outside a transaction and load the entities of the page afterwards.
 */
@Service
public class ProductService {

    private static final Set<String> SORT_FIELDS = Set.of("createdAt", "title", "status");
    private static final Sort DEFAULT_SORT = Sort.by(Sort.Direction.DESC, "createdAt");

    private final ProductRepository productRepository;
    private final CategoryRepository categoryRepository;
    private final SkuRepository skuRepository;
    private final ProductImageRepository productImageRepository;
    private final SpecsJson specsJson;
    private final OutboxService outboxService;
    private final ProductSearchIndex searchIndex;
    private final TransactionTemplate readOnlyTransaction;

    public ProductService(ProductRepository productRepository, CategoryRepository categoryRepository,
            SkuRepository skuRepository, ProductImageRepository productImageRepository, SpecsJson specsJson,
            OutboxService outboxService, ProductSearchIndex searchIndex,
            PlatformTransactionManager transactionManager) {
        this.productRepository = productRepository;
        this.categoryRepository = categoryRepository;
        this.skuRepository = skuRepository;
        this.productImageRepository = productImageRepository;
        this.specsJson = specsJson;
        this.outboxService = outboxService;
        this.searchIndex = searchIndex;
        this.readOnlyTransaction = new TransactionTemplate(transactionManager);
        this.readOnlyTransaction.setReadOnly(true);
    }

    // ---- public catalogue ----

    /**
     * The index is queried outside a transaction, so that a slow Elasticsearch cannot pin one of the
     * five pooled database connections (conventions.md section 5); the entities of the page are
     * loaded afterwards, in a read only transaction of their own.
     */
    public PageResponse<ProductSummary> listPublic(int page, int size, String sort, UUID categoryId, String q) {
        Pageable pageable = PageRequests.of(page, size, sort, SORT_FIELDS, DEFAULT_SORT);
        if (q != null && !q.isBlank()) {
            SearchHits hits = searchIndex.search(q, categoryId, ProductStatus.ACTIVE.name(), page, size,
                    searchSort(sort, pageable));
            return readOnlyTransaction.execute(txStatus -> {
                List<Product> products = loadInOrder(hits.productIds()).stream()
                        .filter(product -> product.getStatus() == ProductStatus.ACTIVE)
                        .toList();
                return PageResponse.of(toSummaries(products), page, size, hits.total());
            });
        }
        return readOnlyTransaction.execute(txStatus -> {
            Page<Product> result = productRepository.findAll(specification(ProductStatus.ACTIVE, categoryId),
                    pageable);
            return PageResponse.of(toSummaries(result.getContent()), page, size, result.getTotalElements());
        });
    }

    @Transactional(readOnly = true)
    public ProductDetail getPublic(UUID productId) {
        Product product = requireProduct(productId);
        if (product.getStatus() != ProductStatus.ACTIVE) {
            throw ApiException.notFound("PRODUCT_NOT_FOUND", "Product " + productId + " does not exist");
        }
        return detail(product);
    }

    /**
     * Snapshots of the SKUs that exist; unknown SKUs are omitted.
     */
    @Transactional(readOnly = true)
    public List<SkuSummary> summaries(List<UUID> skuIds) {
        Map<UUID, Sku> skusById = skuRepository.findAllById(skuIds).stream()
                .collect(Collectors.toMap(Sku::getId, Function.identity()));
        if (skusById.isEmpty()) {
            return List.of();
        }
        List<UUID> productIds = skusById.values().stream().map(Sku::getProductId).distinct().toList();
        Map<UUID, Product> productsById = productRepository.findAllById(productIds).stream()
                .collect(Collectors.toMap(Product::getId, Function.identity()));
        Map<UUID, List<ProductImage>> imagesByProduct = productImageRepository
                .findByProductIdInOrderBySortOrderAscCreatedAtAsc(productIds).stream()
                .collect(Collectors.groupingBy(ProductImage::getProductId));

        List<SkuSummary> summaries = new ArrayList<>();
        for (UUID skuId : skuIds.stream().distinct().toList()) {
            Sku sku = skusById.get(skuId);
            Product product = sku == null ? null : productsById.get(sku.getProductId());
            if (sku == null || product == null) {
                continue;
            }
            summaries.add(new SkuSummary(sku.getId(), product.getId(), product.getTitle(), sku.getSkuCode(),
                    specsJson.read(sku.getSpecs()), imageUrl(imagesByProduct.get(product.getId()), sku, product),
                    product.getStatus().name(), sku.getStatus().name()));
        }
        return summaries;
    }

    // ---- administration ----

    /**
     * Same split as {@link #listPublic}: the index is queried outside a transaction.
     */
    public PageResponse<ProductSummary> listAdmin(int page, int size, String sort, String status, UUID categoryId,
            String q) {
        Pageable pageable = PageRequests.of(page, size, sort, SORT_FIELDS, DEFAULT_SORT);
        ProductStatus filter = (status == null || status.isBlank()) ? null : ProductStatus.from(status, "status");
        if (q != null && !q.isBlank()) {
            SearchHits hits = searchIndex.search(q, categoryId, filter == null ? null : filter.name(), page, size,
                    searchSort(sort, pageable));
            return readOnlyTransaction.execute(txStatus -> {
                List<Product> products = loadInOrder(hits.productIds()).stream()
                        .filter(product -> filter == null || product.getStatus() == filter)
                        .toList();
                return PageResponse.of(toSummaries(products), page, size, hits.total());
            });
        }
        return readOnlyTransaction.execute(txStatus -> {
            Page<Product> result = productRepository.findAll(specification(filter, categoryId), pageable);
            return PageResponse.of(toSummaries(result.getContent()), page, size, result.getTotalElements());
        });
    }

    @Transactional(readOnly = true)
    public ProductDetail getAdmin(UUID productId) {
        return detail(requireProduct(productId));
    }

    @Transactional
    public ProductDetail create(CreateProductRequest request) {
        Category category = requireCategory(request.categoryId());
        Set<String> codes = new HashSet<>();
        for (CreateProductRequest.NewSku newSku : request.skus()) {
            if (!codes.add(newSku.skuCode())) {
                throw ApiException.conflict("DUPLICATE_SKU_CODE",
                        "SKU code " + newSku.skuCode() + " is used twice in the request");
            }
            if (skuRepository.existsBySkuCode(newSku.skuCode())) {
                throw ApiException.conflict("DUPLICATE_SKU_CODE",
                        "SKU code " + newSku.skuCode() + " already exists");
            }
        }
        Instant now = Instant.now();
        Product product = new Product();
        product.setTitle(request.title());
        product.setSubtitle(request.subtitle());
        product.setDescription(request.description());
        product.setCategoryId(category.getId());
        product.setStatus(ProductStatus.DRAFT);
        product.setCreatedAt(now);
        product.setUpdatedAt(now);

        List<Sku> skus = new ArrayList<>();
        try {
            Product saved = productRepository.save(product);
            for (CreateProductRequest.NewSku newSku : request.skus()) {
                Sku sku = new Sku();
                sku.setProductId(saved.getId());
                sku.setSkuCode(newSku.skuCode());
                sku.setSpecs(specsJson.write(newSku.specs()));
                sku.setStatus(SkuStatus.ACTIVE);
                sku.setCreatedAt(now);
                sku.setUpdatedAt(now);
                skus.add(skuRepository.save(sku));
            }
            publishProduct(EventTypes.PRODUCT_CREATED, saved, category, skus);
            for (Sku sku : skus) {
                publishSku(EventTypes.SKU_CREATED, sku);
            }
            return detail(saved, category, skus, List.of());
        } catch (DataIntegrityViolationException e) {
            throw ApiException.conflict("DUPLICATE_SKU_CODE", "A SKU code of the request already exists");
        }
    }

    @Transactional
    public ProductDetail update(UUID productId, UpdateProductRequest request) {
        Product product = requireProduct(productId);
        Category category = requireCategory(request.categoryId());
        product.setTitle(request.title());
        product.setSubtitle(request.subtitle());
        product.setDescription(request.description());
        product.setCategoryId(category.getId());
        product.setUpdatedAt(Instant.now());
        Product saved = productRepository.save(product);
        publishProduct(EventTypes.PRODUCT_UPDATED, saved, category, skusOf(saved.getId()));
        return detail(saved);
    }

    @Transactional
    public ProductDetail updateStatus(UUID productId, String status) {
        ProductStatus target = ProductStatus.from(status, "status");
        Product product = requireProduct(productId);
        if (target == ProductStatus.ACTIVE
                && skuRepository.countByProductIdAndStatus(productId, SkuStatus.ACTIVE) == 0) {
            throw ApiException.conflict("PRODUCT_NOT_ACTIVATABLE",
                    "Product " + productId + " needs at least one ACTIVE SKU");
        }
        product.setStatus(target);
        product.setUpdatedAt(Instant.now());
        Product saved = productRepository.save(product);
        publishProduct(EventTypes.PRODUCT_STATUS_CHANGED, saved, requireCategory(saved.getCategoryId()),
                skusOf(saved.getId()));
        return detail(saved);
    }

    @Transactional
    public void delete(UUID productId) {
        Product product = requireProduct(productId);
        if (product.getStatus() != ProductStatus.DRAFT) {
            throw ApiException.conflict("PRODUCT_NOT_DELETABLE",
                    "Only DRAFT products can be deleted, product " + productId + " is " + product.getStatus());
        }
        productRepository.delete(product);
        outboxService.enqueue(Topics.CATALOG, EventTypes.PRODUCT_DELETED, productId,
                new Events.ProductDeleted(productId, Instant.now()));
    }

    @Transactional
    public SkuDto createSku(UUID productId, CreateSkuRequest request) {
        Product product = requireProduct(productId);
        if (skuRepository.existsBySkuCode(request.skuCode())) {
            throw ApiException.conflict("DUPLICATE_SKU_CODE", "SKU code " + request.skuCode() + " already exists");
        }
        Instant now = Instant.now();
        Sku sku = new Sku();
        sku.setProductId(productId);
        sku.setSkuCode(request.skuCode());
        sku.setSpecs(specsJson.write(request.specs()));
        sku.setStatus(SkuStatus.ACTIVE);
        sku.setCreatedAt(now);
        sku.setUpdatedAt(now);
        Sku saved;
        try {
            saved = skuRepository.save(sku);
        } catch (DataIntegrityViolationException e) {
            throw ApiException.conflict("DUPLICATE_SKU_CODE", "SKU code " + request.skuCode() + " already exists");
        }
        product.setUpdatedAt(now);
        productRepository.save(product);
        publishSku(EventTypes.SKU_CREATED, saved);
        return SkuDto.from(saved, specsJson);
    }

    @Transactional
    public SkuDto updateSku(UUID skuId, UpdateSkuRequest request) {
        Sku sku = skuRepository.findById(skuId)
                .orElseThrow(() -> ApiException.notFound("SKU_NOT_FOUND", "SKU " + skuId + " does not exist"));
        SkuStatus status = SkuStatus.from(request.status(), "status");
        if (!sku.getSkuCode().equals(request.skuCode()) && skuRepository.existsBySkuCode(request.skuCode())) {
            throw ApiException.conflict("DUPLICATE_SKU_CODE", "SKU code " + request.skuCode() + " already exists");
        }
        sku.setSkuCode(request.skuCode());
        sku.setSpecs(specsJson.write(request.specs()));
        sku.setStatus(status);
        sku.setUpdatedAt(Instant.now());
        Sku saved;
        try {
            saved = skuRepository.save(sku);
        } catch (DataIntegrityViolationException e) {
            throw ApiException.conflict("DUPLICATE_SKU_CODE", "SKU code " + request.skuCode() + " already exists");
        }
        publishSku(EventTypes.SKU_UPDATED, saved);
        return SkuDto.from(saved, specsJson);
    }

    // ---- helpers ----

    /**
     * The index orders by relevance when the caller supplied no sort parameter, so that the title and
     * subtitle boosts of the query take effect; an explicit sort is passed on unchanged. The database
     * listing keeps its newest first default.
     */
    private static Sort searchSort(String sort, Pageable pageable) {
        return sort == null || sort.isBlank() ? Sort.unsorted() : pageable.getSort();
    }

    private Specification<Product> specification(ProductStatus status, UUID categoryId) {
        return (root, query, criteriaBuilder) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (status != null) {
                predicates.add(criteriaBuilder.equal(root.get("status"), status));
            }
            if (categoryId != null) {
                predicates.add(criteriaBuilder.equal(root.get("categoryId"), categoryId));
            }
            return criteriaBuilder.and(predicates.toArray(new Predicate[0]));
        };
    }

    private List<Product> loadInOrder(List<UUID> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        Map<UUID, Product> byId = productRepository.findAllById(ids).stream()
                .collect(Collectors.toMap(Product::getId, Function.identity()));
        return ids.stream().map(byId::get).filter(Objects::nonNull).toList();
    }

    private List<Sku> skusOf(UUID productId) {
        return skuRepository.findByProductIdOrderByCreatedAtAscSkuCodeAsc(productId);
    }

    private List<ProductSummary> toSummaries(List<Product> products) {
        if (products.isEmpty()) {
            return List.of();
        }
        Map<UUID, String> categoryNames = categoryNames(products);
        return products.stream()
                .map(product -> new ProductSummary(product.getId(), product.getTitle(), product.getSubtitle(),
                        product.getCategoryId(), categoryNames.get(product.getCategoryId()),
                        ImageUrls.list(product.getMainImageBaseKey()), product.getStatus().name(),
                        product.getCreatedAt()))
                .toList();
    }

    private Map<UUID, String> categoryNames(List<Product> products) {
        List<UUID> ids = products.stream().map(Product::getCategoryId).distinct().toList();
        Map<UUID, String> names = new HashMap<>();
        for (Category category : categoryRepository.findAllById(ids)) {
            names.put(category.getId(), category.getName());
        }
        return names;
    }

    private ProductDetail detail(Product product) {
        return detail(product, requireCategory(product.getCategoryId()), skusOf(product.getId()),
                productImageRepository.findByProductIdOrderBySortOrderAscCreatedAtAsc(product.getId()));
    }

    private ProductDetail detail(Product product, Category category, List<Sku> skus, List<ProductImage> images) {
        return new ProductDetail(product.getId(), product.getTitle(), product.getSubtitle(), product.getDescription(),
                product.getCategoryId(), category.getName(), product.getStatus().name(),
                images.stream().map(ProductImageDto::from).toList(),
                skus.stream().map(sku -> SkuDto.from(sku, specsJson)).toList(),
                product.getCreatedAt(), product.getUpdatedAt());
    }

    private String imageUrl(List<ProductImage> images, Sku sku, Product product) {
        if (images != null) {
            for (ProductImage image : images) {
                if (sku.getId().equals(image.getSkuId())) {
                    return ImageUrls.list(image.getBaseKey());
                }
            }
        }
        return ImageUrls.list(product.getMainImageBaseKey());
    }

    private void publishProduct(String eventType, Product product, Category category, List<Sku> skus) {
        List<Events.SkuSnapshot> snapshots = skus.stream()
                .map(sku -> new Events.SkuSnapshot(sku.getId(), sku.getSkuCode(), specsJson.read(sku.getSpecs()),
                        sku.getStatus().name()))
                .toList();
        outboxService.enqueue(Topics.CATALOG, eventType, product.getId(),
                new Events.ProductChanged(product.getId(), product.getTitle(), product.getSubtitle(),
                        product.getCategoryId(), category.getName(), product.getStatus().name(),
                        product.getMainImageBaseKey(), snapshots, product.getUpdatedAt()));
    }

    private void publishSku(String eventType, Sku sku) {
        outboxService.enqueue(Topics.CATALOG, eventType, sku.getId(),
                new Events.SkuChanged(sku.getId(), sku.getProductId(), sku.getSkuCode(), specsJson.read(sku.getSpecs()),
                        sku.getStatus().name(), sku.getUpdatedAt()));
    }

    private Product requireProduct(UUID productId) {
        return productRepository.findById(productId)
                .orElseThrow(() -> ApiException.notFound("PRODUCT_NOT_FOUND",
                        "Product " + productId + " does not exist"));
    }

    private Category requireCategory(UUID categoryId) {
        return categoryRepository.findById(categoryId)
                .orElseThrow(() -> ApiException.notFound("CATEGORY_NOT_FOUND",
                        "Category " + categoryId + " does not exist"));
    }
}
