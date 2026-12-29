package com.xinxi.ecom.product.catalog;

import java.util.List;
import java.util.UUID;

/**
 * Node of the public category tree, see api/product-service.yaml CategoryNode.
 */
public record CategoryNode(UUID id, String name, String slug, int sortOrder, List<CategoryNode> children) {
}
