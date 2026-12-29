package com.xinxi.ecom.product.catalog;

import com.xinxi.ecom.commons.web.PageResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Product and SKU administration; the security configuration requires ROLE_admin for
 * /api/v1/admin/**.
 */
@RestController
@RequestMapping("/api/v1/admin")
@Validated
public class AdminProductController {

    private final ProductService productService;

    public AdminProductController(ProductService productService) {
        this.productService = productService;
    }

    @GetMapping("/products")
    public PageResponse<ProductSummary> listProducts(@RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String sort,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) UUID categoryId,
            @RequestParam(required = false) @Size(max = 100) String q) {
        return productService.listAdmin(page, size, sort, status, categoryId, q);
    }

    @PostMapping("/products")
    @ResponseStatus(HttpStatus.CREATED)
    public ProductDetail createProduct(@Valid @RequestBody CreateProductRequest request) {
        return productService.create(request);
    }

    @GetMapping("/products/{productId}")
    public ProductDetail getProduct(@PathVariable UUID productId) {
        return productService.getAdmin(productId);
    }

    @PutMapping("/products/{productId}")
    public ProductDetail updateProduct(@PathVariable UUID productId,
            @Valid @RequestBody UpdateProductRequest request) {
        return productService.update(productId, request);
    }

    @DeleteMapping("/products/{productId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteProduct(@PathVariable UUID productId) {
        productService.delete(productId);
    }

    @PatchMapping("/products/{productId}/status")
    public ProductDetail updateProductStatus(@PathVariable UUID productId,
            @Valid @RequestBody ProductStatusRequest request) {
        return productService.updateStatus(productId, request.status());
    }

    @PostMapping("/products/{productId}/skus")
    @ResponseStatus(HttpStatus.CREATED)
    public SkuDto createSku(@PathVariable UUID productId, @Valid @RequestBody CreateSkuRequest request) {
        return productService.createSku(productId, request);
    }

    @PutMapping("/skus/{skuId}")
    public SkuDto updateSku(@PathVariable UUID skuId, @Valid @RequestBody UpdateSkuRequest request) {
        return productService.updateSku(skuId, request);
    }
}
