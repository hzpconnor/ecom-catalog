package com.xinxi.ecom.product.search;

import java.util.UUID;
import org.springframework.data.domain.Sort;

/**
 * Search index of the catalogue. The production implementation talks to Elasticsearch over plain
 * HTTP; the integration test uses an in-memory implementation.
 */
public interface ProductSearchIndex {

    /** Creates the index with its mapping when it does not exist yet. */
    void ensureIndex();

    /** Number of documents in the index. */
    long count();

    /** Adds or replaces one document. */
    void save(ProductDocument document);

    /** Removes a document; a missing document is not an error. */
    void delete(UUID productId);

    /**
     * Full text query with optional filters.
     *
     * @param query      free text, may be null or blank for a filter only query
     * @param categoryId optional category filter
     * @param status     optional status filter
     * @param page       zero based page
     * @param size       page size
     * @param sort       sort order; {@code null} means relevance when a query is present
     */
    SearchHits search(String query, UUID categoryId, String status, int page, int size, Sort sort);
}
