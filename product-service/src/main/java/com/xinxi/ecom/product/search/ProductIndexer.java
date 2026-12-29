package com.xinxi.ecom.product.search;

import com.xinxi.ecom.product.catalog.Category;
import com.xinxi.ecom.product.catalog.CategoryRepository;
import com.xinxi.ecom.product.catalog.Product;
import com.xinxi.ecom.product.catalog.ProductRepository;
import com.xinxi.ecom.product.catalog.Sku;
import com.xinxi.ecom.product.catalog.SkuRepository;
import com.xinxi.ecom.product.support.SpecsJson;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Builds index documents from the database. The database is the source of truth: catalogue events
 * only tell the service which products changed.
 */
@Component
public class ProductIndexer {

    private static final Logger log = LoggerFactory.getLogger(ProductIndexer.class);

    private final ProductRepository productRepository;
    private final CategoryRepository categoryRepository;
    private final SkuRepository skuRepository;
    private final SpecsJson specsJson;
    private final ProductSearchIndex index;

    public ProductIndexer(ProductRepository productRepository, CategoryRepository categoryRepository,
            SkuRepository skuRepository, SpecsJson specsJson, ProductSearchIndex index) {
        this.productRepository = productRepository;
        this.categoryRepository = categoryRepository;
        this.skuRepository = skuRepository;
        this.specsJson = specsJson;
        this.index = index;
    }

    @Transactional(readOnly = true)
    public void indexProduct(UUID productId) {
        productRepository.findById(productId).ifPresentOrElse(
                product -> index.save(document(product)),
                () -> index.delete(productId));
    }

    @Transactional(readOnly = true)
    public void indexProductsOfCategory(UUID categoryId) {
        for (Product product : productRepository.findByCategoryId(categoryId)) {
            index.save(document(product));
        }
    }

    @Transactional(readOnly = true)
    public void indexAll() {
        List<Product> products = productRepository.findAll();
        for (Product product : products) {
            index.save(document(product));
        }
        log.info("Indexed {} products", products.size());
    }

    public void remove(UUID productId) {
        index.delete(productId);
    }

    @Transactional(readOnly = true)
    public ProductDocument document(Product product) {
        Category category = categoryRepository.findById(product.getCategoryId()).orElse(null);
        List<Sku> skus = skuRepository.findByProductIdOrderByCreatedAtAscSkuCodeAsc(product.getId());
        return new ProductDocument(
                product.getId(),
                product.getTitle(),
                product.getSubtitle(),
                product.getDescription(),
                product.getCategoryId(),
                category == null ? null : category.getName(),
                product.getStatus().name(),
                product.getMainImageBaseKey(),
                skus.stream().map(Sku::getId).toList(),
                skus.stream().map(Sku::getSkuCode).toList(),
                specsText(skus),
                skus.stream().map(sku -> sku.getStatus().name()).toList(),
                product.getCreatedAt(),
                product.getUpdatedAt());
    }

    private String specsText(List<Sku> skus) {
        return skus.stream()
                .map(sku -> specsJson.read(sku.getSpecs()).entrySet().stream()
                        .map(entry -> entry.getKey() + " " + entry.getValue())
                        .collect(Collectors.joining(" ")))
                .collect(Collectors.joining(" "));
    }
}
