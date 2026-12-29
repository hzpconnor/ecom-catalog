package com.xinxi.ecom.product.image;

import com.xinxi.ecom.commons.web.ApiException;
import com.xinxi.ecom.product.catalog.Product;
import com.xinxi.ecom.product.catalog.ProductImage;
import com.xinxi.ecom.product.catalog.ProductImageDto;
import com.xinxi.ecom.product.catalog.ProductImageRepository;
import com.xinxi.ecom.product.catalog.ProductRepository;
import com.xinxi.ecom.product.catalog.Sku;
import com.xinxi.ecom.product.catalog.SkuRepository;
import com.xinxi.ecom.product.search.ProductIndexer;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/**
 * Upload and removal of product images. The objects are content addressed, so an upload of the same
 * bytes twice writes the same three keys again and never duplicates a row for the same product.
 */
@Service
public class ImageService {

    private static final Logger log = LoggerFactory.getLogger(ImageService.class);

    private final ProductRepository productRepository;
    private final SkuRepository skuRepository;
    private final ProductImageRepository productImageRepository;
    private final ImageProcessor imageProcessor;
    private final ImageStorage imageStorage;
    private final ProductIndexer productIndexer;
    private final int maxPerRequest;

    public ImageService(ProductRepository productRepository, SkuRepository skuRepository,
            ProductImageRepository productImageRepository, ImageProcessor imageProcessor, ImageStorage imageStorage,
            ProductIndexer productIndexer,
            @Value("${ecom.product.image.max-per-request:10}") int maxPerRequest) {
        this.productRepository = productRepository;
        this.skuRepository = skuRepository;
        this.productImageRepository = productImageRepository;
        this.imageProcessor = imageProcessor;
        this.imageStorage = imageStorage;
        this.productIndexer = productIndexer;
        this.maxPerRequest = maxPerRequest;
    }

    @Transactional
    public List<ProductImageDto> upload(UUID productId, List<MultipartFile> files, String role, UUID skuId) {
        Product product = productRepository.findById(productId)
                .orElseThrow(() -> ApiException.notFound("PRODUCT_NOT_FOUND",
                        "Product " + productId + " does not exist"));
        if (files == null || files.isEmpty()) {
            throw ApiException.badRequest("VALIDATION_ERROR", "At least one file must be uploaded");
        }
        if (files.size() > maxPerRequest) {
            throw ApiException.badRequest("VALIDATION_ERROR",
                    "At most " + maxPerRequest + " files can be uploaded at once");
        }
        ImageRole imageRole = ImageRole.from(role, "role");
        if (skuId != null) {
            Sku sku = skuRepository.findById(skuId)
                    .orElseThrow(() -> ApiException.notFound("SKU_NOT_FOUND", "SKU " + skuId + " does not exist"));
            if (!sku.getProductId().equals(productId)) {
                throw ApiException.notFound("SKU_NOT_FOUND",
                        "SKU " + skuId + " does not belong to product " + productId);
            }
        }

        List<ProductImage> existing = productImageRepository
                .findByProductIdOrderBySortOrderAscCreatedAtAsc(productId);
        int sortOrder = existing.stream().mapToInt(ProductImage::getSortOrder).max().orElse(-1) + 1;

        List<ProductImageDto> uploaded = new ArrayList<>();
        String lastMainBaseKey = null;
        for (MultipartFile file : files) {
            ProcessedImage processed = imageProcessor.process(read(file));
            imageStorage.put(processed.originalKey(), processed.original(), processed.contentType());
            imageStorage.put(processed.listKey(), processed.list(), "image/jpeg");
            imageStorage.put(processed.thumbnailKey(), processed.thumbnail(), "image/jpeg");

            ProductImage image = new ProductImage();
            image.setProductId(productId);
            image.setSkuId(skuId);
            image.setRole(imageRole);
            image.setBaseKey(processed.baseKey());
            image.setOriginalExt(processed.extension());
            image.setContentType(processed.contentType());
            image.setWidth(processed.width());
            image.setHeight(processed.height());
            image.setSizeBytes(processed.sizeBytes());
            image.setSortOrder(sortOrder++);
            image.setCreatedAt(Instant.now());
            uploaded.add(ProductImageDto.from(productImageRepository.save(image)));
            if (imageRole == ImageRole.MAIN) {
                lastMainBaseKey = processed.baseKey();
            }
        }

        if (lastMainBaseKey != null) {
            product.setMainImageBaseKey(lastMainBaseKey);
            product.setUpdatedAt(Instant.now());
            productRepository.save(product);
        }
        refreshIndex(productId);
        return uploaded;
    }

    @Transactional
    public void delete(UUID imageId) {
        ProductImage image = productImageRepository.findById(imageId)
                .orElseThrow(() -> ApiException.notFound("IMAGE_NOT_FOUND",
                        "Image " + imageId + " does not exist"));
        productImageRepository.delete(image);

        Product product = productRepository.findById(image.getProductId()).orElse(null);
        if (product != null && image.getBaseKey().equals(product.getMainImageBaseKey())) {
            List<ProductImage> remaining = productImageRepository
                    .findByProductIdOrderBySortOrderAscCreatedAtAsc(product.getId());
            String replacement = remaining.stream()
                    .filter(candidate -> candidate.getRole() == ImageRole.MAIN)
                    .map(ProductImage::getBaseKey)
                    .findFirst()
                    .orElse(null);
            product.setMainImageBaseKey(replacement);
            product.setUpdatedAt(Instant.now());
            productRepository.save(product);
        }
        refreshIndex(image.getProductId());
    }

    /**
     * The image objects are content addressed and may be shared, so deleting a row never removes
     * the objects from the bucket.
     */
    private void refreshIndex(UUID productId) {
        try {
            productIndexer.indexProduct(productId);
        } catch (RuntimeException e) {
            log.warn("Search index was not refreshed after an image change of product {}: {}",
                    productId, e.getMessage());
        }
    }

    private static byte[] read(MultipartFile file) {
        try {
            return file.getBytes();
        } catch (IOException e) {
            throw ApiException.badRequest("INVALID_IMAGE", "The uploaded file could not be read");
        }
    }
}
