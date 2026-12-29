package com.xinxi.ecom.product.search;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * Creates the index when it is missing and reindexes the catalogue from the database when the index
 * is empty, so that the seeded demo products become searchable (demo-data.md). A failure is logged
 * and never stops the application: search then answers 503 until the index is reachable.
 */
@Component
public class ProductIndexInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(ProductIndexInitializer.class);

    private final ProductSearchIndex index;
    private final ProductIndexer productIndexer;

    public ProductIndexInitializer(ProductSearchIndex index, ProductIndexer productIndexer) {
        this.index = index;
        this.productIndexer = productIndexer;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            index.ensureIndex();
            long documents = index.count();
            if (documents == 0) {
                log.info("Search index is empty, reindexing the catalogue from the database");
                productIndexer.indexAll();
            } else {
                log.info("Search index already holds {} documents", documents);
            }
        } catch (RuntimeException e) {
            log.warn("Search index could not be prepared at startup: {}", e.getMessage());
        }
    }
}
