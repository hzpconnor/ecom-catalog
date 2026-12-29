package com.xinxi.ecom.product.image;

import com.xinxi.ecom.product.catalog.ProductImageDto;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * Image upload and removal; the security configuration requires ROLE_admin for /api/v1/admin/**.
 */
@RestController
@RequestMapping("/api/v1/admin")
public class AdminProductImageController {

    private final ImageService imageService;

    public AdminProductImageController(ImageService imageService) {
        this.imageService = imageService;
    }

    @PostMapping(value = "/products/{productId}/images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public List<ProductImageDto> uploadProductImages(@PathVariable UUID productId,
            @RequestParam(value = "files", required = false) List<MultipartFile> files,
            @RequestParam(value = "role", required = false) String role,
            @RequestParam(value = "skuId", required = false) UUID skuId) {
        return imageService.upload(productId, files, role, skuId);
    }

    @DeleteMapping("/product-images/{imageId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteProductImage(@PathVariable UUID imageId) {
        imageService.delete(imageId);
    }
}
