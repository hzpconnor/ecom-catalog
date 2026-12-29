package com.xinxi.ecom.product.search;

import java.util.List;
import java.util.UUID;

/**
 * Result of an index query: the total number of matches and the ids of the requested page, in
 * relevance or sort order.
 */
public record SearchHits(long total, List<UUID> productIds) {
}
