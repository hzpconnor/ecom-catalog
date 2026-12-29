package com.xinxi.ecom.product.catalog;

import com.xinxi.ecom.commons.web.PageResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Anonymous catalogue endpoints of the storefront and of the order flow.
 */
@RestController
@RequestMapping("/api/v1/products")
@Validated
public class ProductController {

    private final ProductService productService;

    public ProductController(ProductService productService) {
        this.productService = productService;
    }

    @GetMapping
    public PageResponse<ProductSummary> listProducts(@RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String sort,
            @RequestParam(required = false) UUID categoryId,
            @RequestParam(required = false) @Size(max = 100) String q) {
        return productService.listPublic(page, size, sort, categoryId, q);
    }

    @GetMapping("/{productId}")
    public ProductDetail getProduct(@PathVariable UUID productId) {
        return productService.getPublic(productId);
    }

    @PostMapping("/summaries")
    public List<SkuSummary> getSkuSummaries(@Valid @RequestBody SkuIdsRequest request) {
        return productService.summaries(request.skuIds());
    }
}
