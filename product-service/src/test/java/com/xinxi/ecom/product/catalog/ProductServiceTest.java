package com.xinxi.ecom.product.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;

import com.xinxi.ecom.commons.event.EventTypes;
import com.xinxi.ecom.commons.event.Topics;
import com.xinxi.ecom.commons.outbox.OutboxService;
import com.xinxi.ecom.commons.web.ApiException;
import com.xinxi.ecom.commons.web.PageResponse;
import com.xinxi.ecom.product.search.ProductSearchIndex;
import com.xinxi.ecom.product.search.SearchHits;
import com.xinxi.ecom.product.support.SpecsJson;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(MockitoExtension.class)
class ProductServiceTest {

    @Mock
    private ProductRepository productRepository;

    @Mock
    private CategoryRepository categoryRepository;

    @Mock
    private SkuRepository skuRepository;

    @Mock
    private ProductImageRepository productImageRepository;

    @Mock
    private OutboxService outboxService;

    @Mock
    private ProductSearchIndex searchIndex;

    private ProductService productService;

    @BeforeEach
    void setUp() {
        productService = new ProductService(productRepository, categoryRepository, skuRepository,
                productImageRepository, new SpecsJson(JsonMapper.builder().build()), outboxService, searchIndex,
                transactionManager());
    }

    @Test
    void createRejectsASkuCodeThatAlreadyExists() {
        UUID categoryId = UUID.randomUUID();
        given(categoryRepository.findById(categoryId)).willReturn(Optional.of(category(categoryId)));
        given(skuRepository.existsBySkuCode("X1-BLK-256")).willReturn(true);

        CreateProductRequest request = new CreateProductRequest("Phone", null, null, categoryId,
                List.of(new CreateProductRequest.NewSku("X1-BLK-256", Map.of("color", "black"))));

        assertThatThrownBy(() -> productService.create(request))
                .isInstanceOf(ApiException.class)
                .satisfies(thrown -> assertThat(((ApiException) thrown).code()).isEqualTo("DUPLICATE_SKU_CODE"));
        then(outboxService).shouldHaveNoInteractions();
    }

    @Test
    void createPublishesTheProductAndEverySku() {
        UUID categoryId = UUID.randomUUID();
        given(categoryRepository.findById(categoryId)).willReturn(Optional.of(category(categoryId)));
        given(skuRepository.existsBySkuCode(any())).willReturn(false);
        given(productRepository.save(any(Product.class))).willAnswer(invocation -> {
            Product product = invocation.getArgument(0);
            product.setId(UUID.randomUUID());
            return product;
        });
        given(skuRepository.save(any(Sku.class))).willAnswer(invocation -> {
            Sku sku = invocation.getArgument(0);
            sku.setId(UUID.randomUUID());
            return sku;
        });

        CreateProductRequest request = new CreateProductRequest("Phone", "sub", "desc", categoryId,
                List.of(new CreateProductRequest.NewSku("A", Map.of("color", "black")),
                        new CreateProductRequest.NewSku("B", Map.of("color", "white"))));

        ProductDetail created = productService.create(request);

        assertThat(created.status()).isEqualTo("DRAFT");
        assertThat(created.skus()).hasSize(2);
        assertThat(created.skus()).extracting(SkuDto::skuCode).containsExactly("A", "B");
        then(outboxService).should().enqueue(eq(Topics.CATALOG), eq(EventTypes.PRODUCT_CREATED),
                eq(created.productId()), any());
        then(outboxService).should().enqueue(eq(Topics.CATALOG), eq(EventTypes.SKU_CREATED),
                eq(created.skus().get(0).skuId()), any());
        then(outboxService).should().enqueue(eq(Topics.CATALOG), eq(EventTypes.SKU_CREATED),
                eq(created.skus().get(1).skuId()), any());
    }

    @Test
    void activationNeedsAtLeastOneActiveSku() {
        UUID productId = UUID.randomUUID();
        given(productRepository.findById(productId)).willReturn(Optional.of(product(productId, ProductStatus.DRAFT)));
        given(skuRepository.countByProductIdAndStatus(productId, SkuStatus.ACTIVE)).willReturn(0L);

        assertThatThrownBy(() -> productService.updateStatus(productId, "ACTIVE"))
                .isInstanceOf(ApiException.class)
                .satisfies(thrown -> assertThat(((ApiException) thrown).code()).isEqualTo("PRODUCT_NOT_ACTIVATABLE"));
    }

    @Test
    void onlyDraftProductsCanBeDeleted() {
        UUID productId = UUID.randomUUID();
        given(productRepository.findById(productId)).willReturn(Optional.of(product(productId, ProductStatus.ACTIVE)));

        assertThatThrownBy(() -> productService.delete(productId))
                .isInstanceOf(ApiException.class)
                .satisfies(thrown -> assertThat(((ApiException) thrown).code()).isEqualTo("PRODUCT_NOT_DELETABLE"));
        then(outboxService).shouldHaveNoInteractions();
    }

    @Test
    void deletingADraftProductPublishesTheEvent() {
        UUID productId = UUID.randomUUID();
        given(productRepository.findById(productId)).willReturn(Optional.of(product(productId, ProductStatus.DRAFT)));

        productService.delete(productId);

        then(productRepository).should().delete(any(Product.class));
        then(outboxService).should().enqueue(eq(Topics.CATALOG), eq(EventTypes.PRODUCT_DELETED), eq(productId), any());
    }

    @Test
    void thePublicDetailHidesANonActiveProduct() {
        UUID productId = UUID.randomUUID();
        given(productRepository.findById(productId)).willReturn(Optional.of(product(productId, ProductStatus.OFFLINE)));

        assertThatThrownBy(() -> productService.getPublic(productId))
                .isInstanceOf(ApiException.class)
                .satisfies(thrown -> assertThat(((ApiException) thrown).code()).isEqualTo("PRODUCT_NOT_FOUND"));
    }

    @Test
    void listPublicSearchesByRelevanceWhenTheCallerSuppliedNoSort() {
        UUID productId = UUID.randomUUID();
        UUID categoryId = UUID.randomUUID();
        given(searchIndex.search(eq("phone"), isNull(), eq("ACTIVE"), eq(0), eq(20), any(Sort.class)))
                .willReturn(new SearchHits(1, List.of(productId)));
        given(productRepository.findAllById(List.of(productId)))
                .willReturn(List.of(product(productId, categoryId, ProductStatus.ACTIVE)));
        given(categoryRepository.findAllById(List.of(categoryId))).willReturn(List.of(category(categoryId)));

        PageResponse<ProductSummary> page = productService.listPublic(0, 20, null, null, "phone");

        assertThat(page.items()).extracting(ProductSummary::productId).containsExactly(productId);
        assertThat(page.totalElements()).isEqualTo(1);
        ArgumentCaptor<Sort> sort = ArgumentCaptor.forClass(Sort.class);
        then(searchIndex).should().search(eq("phone"), isNull(), eq("ACTIVE"), eq(0), eq(20), sort.capture());
        assertThat(sort.getValue().isUnsorted()).isTrue();
    }

    @Test
    void listPublicPassesAnExplicitSortToTheIndex() {
        UUID productId = UUID.randomUUID();
        UUID categoryId = UUID.randomUUID();
        given(searchIndex.search(eq("phone"), isNull(), eq("ACTIVE"), eq(0), eq(20), any(Sort.class)))
                .willReturn(new SearchHits(1, List.of(productId)));
        given(productRepository.findAllById(List.of(productId)))
                .willReturn(List.of(product(productId, categoryId, ProductStatus.ACTIVE)));
        given(categoryRepository.findAllById(List.of(categoryId))).willReturn(List.of(category(categoryId)));

        productService.listPublic(0, 20, "title,asc", null, "phone");

        ArgumentCaptor<Sort> sort = ArgumentCaptor.forClass(Sort.class);
        then(searchIndex).should().search(eq("phone"), isNull(), eq("ACTIVE"), eq(0), eq(20), sort.capture());
        assertThat(sort.getValue()).isEqualTo(Sort.by(Sort.Direction.ASC, "title"));
    }

    @Test
    void listAdminSearchesByRelevanceWhenTheCallerSuppliedNoSort() {
        UUID productId = UUID.randomUUID();
        UUID categoryId = UUID.randomUUID();
        given(searchIndex.search(eq("phone"), isNull(), isNull(), eq(0), eq(20), any(Sort.class)))
                .willReturn(new SearchHits(1, List.of(productId)));
        given(productRepository.findAllById(List.of(productId)))
                .willReturn(List.of(product(productId, categoryId, ProductStatus.ACTIVE)));
        given(categoryRepository.findAllById(List.of(categoryId))).willReturn(List.of(category(categoryId)));

        productService.listAdmin(0, 20, null, null, null, "phone");

        ArgumentCaptor<Sort> sort = ArgumentCaptor.forClass(Sort.class);
        then(searchIndex).should().search(eq("phone"), isNull(), isNull(), eq(0), eq(20), sort.capture());
        assertThat(sort.getValue().isUnsorted()).isTrue();
    }

    @Test
    void listPublicKeepsTheNewestFirstDefaultOfTheDatabaseListing() {
        given(productRepository.findAll(any(Specification.class), any(Pageable.class)))
                .willReturn(new PageImpl<>(List.of()));

        productService.listPublic(0, 20, null, null, null);

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        then(productRepository).should().findAll(any(Specification.class), pageable.capture());
        assertThat(pageable.getValue().getSort()).isEqualTo(Sort.by(Sort.Direction.DESC, "createdAt"));
    }

    @Test
    void summariesOmitUnknownSkusAndUseTheProductImage() {
        UUID productId = UUID.randomUUID();
        UUID skuId = UUID.randomUUID();
        UUID unknownSkuId = UUID.randomUUID();
        Sku sku = new Sku();
        sku.setId(skuId);
        sku.setProductId(productId);
        sku.setSkuCode("X1-BLK-256");
        sku.setSpecs("{\"color\":\"black\"}");
        sku.setStatus(SkuStatus.ACTIVE);
        sku.setCreatedAt(Instant.now());
        sku.setUpdatedAt(Instant.now());
        Product product = product(productId, ProductStatus.ACTIVE);
        product.setMainImageBaseKey("p/abc");

        given(skuRepository.findAllById(List.of(skuId, unknownSkuId))).willReturn(List.of(sku));
        given(productRepository.findAllById(List.of(productId))).willReturn(List.of(product));
        given(productImageRepository.findByProductIdInOrderBySortOrderAscCreatedAtAsc(List.of(productId)))
                .willReturn(List.of());

        List<SkuSummary> summaries = productService.summaries(List.of(skuId, unknownSkuId));

        assertThat(summaries).hasSize(1);
        SkuSummary summary = summaries.get(0);
        assertThat(summary.skuId()).isEqualTo(skuId);
        assertThat(summary.specs()).containsEntry("color", "black");
        assertThat(summary.imageUrl()).isEqualTo("/media/p/abc/list.jpg");
        assertThat(summary.productStatus()).isEqualTo("ACTIVE");
        assertThat(summary.skuStatus()).isEqualTo("ACTIVE");
    }

    private static Category category(UUID categoryId) {
        Category category = new Category();
        category.setId(categoryId);
        category.setName("Digital");
        category.setSlug("digital");
        category.setSortOrder(10);
        category.setStatus(CategoryStatus.ACTIVE);
        category.setCreatedAt(Instant.now());
        category.setUpdatedAt(Instant.now());
        return category;
    }

    private static Product product(UUID productId, ProductStatus status) {
        return product(productId, UUID.randomUUID(), status);
    }

    private static Product product(UUID productId, UUID categoryId, ProductStatus status) {
        Product product = new Product();
        product.setId(productId);
        product.setTitle("Phone");
        product.setCategoryId(categoryId);
        product.setStatus(status);
        product.setCreatedAt(Instant.now());
        product.setUpdatedAt(Instant.now());
        return product;
    }

    /**
     * The listings only need the callback to run; the transaction itself is a no-op in a unit test.
     */
    private static PlatformTransactionManager transactionManager() {
        return new PlatformTransactionManager() {
            @Override
            public TransactionStatus getTransaction(TransactionDefinition definition) {
                return new SimpleTransactionStatus();
            }

            @Override
            public void commit(TransactionStatus status) {
            }

            @Override
            public void rollback(TransactionStatus status) {
            }
        };
    }
}
