package ali.ragab.saas_multi_tennant_app.integration;

import ali.ragab.saas_multi_tennant_app.agents.rag.EmbeddingGenerationException;
import ali.ragab.saas_multi_tennant_app.agents.rag.KnowledgeDocumentStatus;
import ali.ragab.saas_multi_tennant_app.agents.rag.KnowledgeSourceType;
import ali.ragab.saas_multi_tennant_app.agents.rag.SimilaritySearchService;
import ali.ragab.saas_multi_tennant_app.agents.rag.VectorSearchFilter;
import ali.ragab.saas_multi_tennant_app.agents.rag.VectorSearchResult;
import ali.ragab.saas_multi_tennant_app.common.PageResponse;
import ali.ragab.saas_multi_tennant_app.config.TenantContext;
import ali.ragab.saas_multi_tennant_app.entities.KnowledgeDocument;
import ali.ragab.saas_multi_tennant_app.entities.Product;
import ali.ragab.saas_multi_tennant_app.entities.PurchaseOrderStatus;
import ali.ragab.saas_multi_tennant_app.entities.RagQuery;
import ali.ragab.saas_multi_tennant_app.entities.Vendor;
import ali.ragab.saas_multi_tennant_app.entities.VendorProduct;
import ali.ragab.saas_multi_tennant_app.repositories.KnowledgeDocumentRepository;
import ali.ragab.saas_multi_tennant_app.repositories.ProductRepository;
import ali.ragab.saas_multi_tennant_app.repositories.RagQueryRepository;
import ali.ragab.saas_multi_tennant_app.repositories.VendorProductRepository;
import ali.ragab.saas_multi_tennant_app.repositories.VendorRepository;
import ali.ragab.saas_multi_tennant_app.requests.KnowledgeReindexRequest;
import ali.ragab.saas_multi_tennant_app.requests.KnowledgeUploadRequest;
import ali.ragab.saas_multi_tennant_app.requests.PurchaseOrderLineRequest;
import ali.ragab.saas_multi_tennant_app.requests.PurchaseOrderRequest;
import ali.ragab.saas_multi_tennant_app.requests.VendorProductRequest;
import ali.ragab.saas_multi_tennant_app.responses.KnowledgeDocumentResponse;
import ali.ragab.saas_multi_tennant_app.responses.KnowledgeReindexResponse;
import ali.ragab.saas_multi_tennant_app.responses.PurchaseOrderResponse;
import ali.ragab.saas_multi_tennant_app.services.KnowledgeDocumentService;
import ali.ragab.saas_multi_tennant_app.services.PurchaseOrderService;
import ali.ragab.saas_multi_tennant_app.services.TenantMigrationService;
import ali.ragab.saas_multi_tennant_app.services.VendorService;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.cache.CacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;

@SpringBootTest(properties = {
        "app.platform-admin.username=platform-admin",
        "app.platform-admin.email=platform-admin@example.com",
        "app.platform-admin.password=platform-admin",
        "app.tenant-migrations.migrate-on-startup=false",
        "spring.ai.ollama.init.pull-model-strategy=never"
})
@Testcontainers(disabledWithoutDocker = true)
@Import(KnowledgeRagEndToEndIntegrationTest.EmbeddingTestConfig.class)
class KnowledgeRagEndToEndIntegrationTest {

    private static final String SCHEMA_A = "tenant_rag_e2e_a";
    private static final String SCHEMA_B = "tenant_rag_e2e_b";
    private static final String TENANT_A = "rag-e2e-tenant-a";
    private static final String TENANT_B = "rag-e2e-tenant-b";

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("pgvector/pgvector:pg17");

    @Autowired private TenantMigrationService tenantMigrationService;
    @Autowired private KnowledgeDocumentService knowledgeDocumentService;
    @Autowired private SimilaritySearchService similaritySearchService;
    @Autowired private KnowledgeDocumentRepository knowledgeDocumentRepository;
    @Autowired private RagQueryRepository ragQueryRepository;
    @Autowired private VendorRepository vendorRepository;
    @Autowired private ProductRepository productRepository;
    @Autowired private VendorProductRepository vendorProductRepository;
    @Autowired private VendorService vendorService;
    @Autowired private PurchaseOrderService purchaseOrderService;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private CacheManager cacheManager;
    @Autowired private EmbeddingModel embeddingModel;
    @Autowired private StubState stubState;

    @DynamicPropertySource
    static void databaseProperties(final DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @BeforeEach
    void setUp() {
        TenantContext.clearCurrentTenant();
        reset(embeddingModel);
        stubState.reset();
        doAnswer(invocation -> {
            stubState.calls.incrementAndGet();
            if (stubState.fail.get()) {
                throw new IllegalStateException("provider down");
            }
            if (stubState.wrongDimension.get()) {
                return new float[]{1.0f, 0.0f, 0.0f};
            }
            final String text = invocation.getArgument(0, String.class);
            final float[] vector = new float[768];
            vector[text.contains("catalog") || text.contains("Vendor:") ? 1 : 0] = 1.0f;
            return vector;
        }).when(embeddingModel).embed(anyString());

        cleanup();
        jdbcTemplate.execute("CREATE SCHEMA " + SCHEMA_A);
        jdbcTemplate.execute("CREATE SCHEMA " + SCHEMA_B);
        tenantMigrationService.migrateSchema(SCHEMA_A);
        tenantMigrationService.migrateSchema(SCHEMA_B);
        insertTenant(TENANT_A, "rag_e2e_a", "rag-e2e-a@example.com");
        insertTenant(TENANT_B, "rag_e2e_b", "rag-e2e-b@example.com");
        cacheManager.getCache("tenantSchemas").clear();
        useTenant(TENANT_A, SCHEMA_A);
    }

    @AfterEach
    void tearDown() {
        TenantContext.clearCurrentTenant();
        cleanup();
        cacheManager.getCache("tenantSchemas").clear();
    }

    @Test
    @DisplayName("Contract upload (PDF/TXT), catalog reindex, metadata filters, and rag_queries logging work end-to-end")
    void uploadContractAndCatalogAreSearchableAndLogged() throws IOException {
        final Vendor vendor = vendorRepository.saveAndFlush(Vendor.builder()
                .name("Acme Supply").code("ACME-1").currency("USD").active(true).build());
        final Product product = productRepository.saveAndFlush(Product.builder()
                .name("Steel Bolt").reference("SKU-118").description("M8 bolt").price(new BigDecimal("12.50"))
                .unitOfMeasure("UNIT").alertThreshold(5).active(true).build());
        vendorProductRepository.saveAndFlush(VendorProduct.builder()
                .vendor(vendor).product(product).unitPrice(new BigDecimal("11.2500")).currency("USD")
                .leadTimeDays(7).minOrderQty(10).active(true).validFrom(LocalDate.of(2026, 1, 1)).build());

        final KnowledgeDocumentResponse uploadedPdf = knowledgeDocumentService.upload(KnowledgeUploadRequest.builder()
                .file(new MockMultipartFile("file", "acme-msa.pdf", "application/pdf",
                        createPdf("1. Pricing", "Acme pricing clause for SKU-118 is 11.25 USD.")))
                .sourceType(KnowledgeSourceType.CONTRACT)
                .vendorId(vendor.getId())
                .sku("SKU-118")
                .docDate(LocalDate.of(2026, 2, 1))
                .title("Acme MSA")
                .sourceRefId("MSA-ACME-2026")
                .build());
        assertEquals(KnowledgeDocumentStatus.READY, uploadedPdf.getStatus());
        assertEquals(1L, uploadedPdf.getChunkCount());

        final KnowledgeReindexResponse reindex = knowledgeDocumentService.reindex(
                KnowledgeReindexRequest.builder().sourceType(KnowledgeSourceType.VENDOR_CATALOG).build());
        assertEquals(1, reindex.getReadyCount());

        final List<VectorSearchResult> contractHits = similaritySearchService.search(
                "pricing clause",
                new VectorSearchFilter(KnowledgeSourceType.CONTRACT, vendor.getId(), "SKU-118", null, null, 5));
        assertEquals(1, contractHits.size());
        assertTrue(contractHits.getFirst().content().contains("11.25 USD"));

        final List<VectorSearchResult> catalogHits = similaritySearchService.search(
                "Vendor: Steel Bolt catalog",
                new VectorSearchFilter(KnowledgeSourceType.VENDOR_CATALOG, vendor.getId(), "SKU-118", null, null, 5));
        assertEquals(1, catalogHits.size());
        assertTrue(catalogHits.getFirst().content().contains("Vendor: Acme Supply"));

        final List<RagQuery> queries = ragQueryRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(0, 10)).getContent();
        assertEquals(2, queries.size());
        assertNull(queries.getFirst().getAnswer());
        assertEquals("nomic-embed-text", queries.getFirst().getModel());
        assertTrue(queries.getFirst().getLatencyMs() >= 0);
        assertEquals(1, queries.getFirst().getRetrievedChunkIds().size());
        assertEquals("SKU-118", queries.getFirst().getFilters().get("sku").asString());

        // Cross-tenant isolation: Tenant B with identical vendorId & SKU cannot see Tenant A's documents, chunks, or rag_queries.
        useTenant(TENANT_B, SCHEMA_B);
        jdbcTemplate.update(
                "INSERT INTO " + SCHEMA_B + ".vendors (id, created_at, created_by, deleted, name, code, currency, active) "
                        + "VALUES (?, now(), 'test', false, 'Other Supply', 'OTHER-1', 'USD', true)",
                vendor.getId());
        final PageResponse<KnowledgeDocumentResponse> tenantBDocs =
                knowledgeDocumentService.findAll(null, vendor.getId(), "SKU-118", 0, 10);
        assertEquals(0, tenantBDocs.getTotalElements());
        assertTrue(similaritySearchService.search(
                "pricing clause",
                new VectorSearchFilter(null, vendor.getId(), "SKU-118", null, null, 5)).isEmpty());
        assertEquals(1, ragQueryRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(0, 10)).getTotalElements());
    }

    @Test
    @DisplayName("Contract upload is idempotent, replaces changed content, preserves chunks on failure, and deletes chunks on delete")
    void contractLifecycleIdempotencyFailureAndDelete() {
        final KnowledgeUploadRequest v1 = KnowledgeUploadRequest.builder()
                .file(new MockMultipartFile("file", "msa.txt", "text/plain",
                        "1. Terms\nOriginal net 30 clause.".getBytes(StandardCharsets.UTF_8)))
                .sourceType(KnowledgeSourceType.CONTRACT)
                .sku("SKU-100")
                .sourceRefId("CONTRACT-100")
                .build();
        final KnowledgeDocumentResponse first = knowledgeDocumentService.upload(v1);
        assertEquals(KnowledgeDocumentStatus.READY, first.getStatus());
        final int callsAfterFirst = stubState.calls.get();

        // Identical re-upload skips embedding and creates no duplicates.
        final KnowledgeDocumentResponse duplicate = knowledgeDocumentService.upload(v1);
        assertEquals(first.getId(), duplicate.getId());
        assertEquals(callsAfterFirst, stubState.calls.get());

        // Failed re-upload preserves prior good chunks and marks FAILED.
        stubState.fail.set(true);
        final KnowledgeDocumentResponse failed = knowledgeDocumentService.upload(KnowledgeUploadRequest.builder()
                .file(new MockMultipartFile("file", "msa.txt", "text/plain",
                        "1. Terms\nUpdated net 45 clause.".getBytes(StandardCharsets.UTF_8)))
                .sourceType(KnowledgeSourceType.CONTRACT)
                .sku("SKU-100")
                .sourceRefId("CONTRACT-100")
                .build());
        stubState.fail.set(false);
        assertEquals(KnowledgeDocumentStatus.FAILED, failed.getStatus());
        assertEquals(1L, failed.getChunkCount());
        assertTrue(similaritySearchService.search("terms", VectorSearchFilter.defaults())
                .getFirst().content().contains("Original net 30"));

        // Dimension mismatch fails clearly without corrupting prior chunks.
        stubState.wrongDimension.set(true);
        final KnowledgeDocumentResponse mismatch = knowledgeDocumentService.reingest(first.getId());
        stubState.wrongDimension.set(false);
        assertEquals(KnowledgeDocumentStatus.FAILED, mismatch.getStatus());
        assertTrue(mismatch.getError().toLowerCase().contains("dimension"));
        assertEquals(1L, mismatch.getChunkCount());

        // Successful replacement updates chunks atomically.
        final KnowledgeDocumentResponse replaced = knowledgeDocumentService.upload(KnowledgeUploadRequest.builder()
                .file(new MockMultipartFile("file", "msa.txt", "text/plain",
                        "1. Terms\nUpdated net 45 clause.".getBytes(StandardCharsets.UTF_8)))
                .sourceType(KnowledgeSourceType.CONTRACT)
                .sku("SKU-100")
                .sourceRefId("CONTRACT-100")
                .build());
        assertEquals(KnowledgeDocumentStatus.READY, replaced.getStatus());
        assertTrue(similaritySearchService.search("terms", VectorSearchFilter.defaults())
                .getFirst().content().contains("Updated net 45"));

        // Delete removes chunks physically and soft-deletes the document.
        knowledgeDocumentService.delete(first.getId());
        assertEquals(0, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM " + SCHEMA_A + ".knowledge_chunks WHERE document_id = ?",
                Integer.class, first.getId()));
        assertTrue(similaritySearchService.search("terms", VectorSearchFilter.defaults()).isEmpty());
        assertEquals(0, knowledgeDocumentService.findAll(null, null, null, 0, 10).getTotalElements());
    }

    @Test
    @DisplayName("Embedding dimension mismatch on a new upload fails cleanly without storing chunks")
    void dimensionMismatchFailsCleanlyOnNewUpload() {
        stubState.wrongDimension.set(true);
        final KnowledgeDocumentResponse response = knowledgeDocumentService.upload(KnowledgeUploadRequest.builder()
                .file(new MockMultipartFile("file", "bad-dim.txt", "text/plain",
                        "1. Terms\nDimension check.".getBytes(StandardCharsets.UTF_8)))
                .sourceType(KnowledgeSourceType.CONTRACT)
                .sourceRefId("DIM-CHECK")
                .build());

        assertEquals(KnowledgeDocumentStatus.FAILED, response.getStatus());
        assertEquals(0L, response.getChunkCount());
        assertTrue(response.getError().toLowerCase().contains("dimension"));
    }

    @Test
    @DisplayName("Failed post-commit ingestion does not roll back VendorService or PurchaseOrderService transactions")
    void failedBusinessEventIngestionDoesNotRollBackVendorOrPurchaseOrder() throws InterruptedException {
        final Vendor vendor = vendorRepository.saveAndFlush(Vendor.builder()
                .name("Resilient Vendor").code("RES-1").currency("USD").active(true).build());
        final Product product = productRepository.saveAndFlush(Product.builder()
                .name("Resilient Bolt").reference("SKU-RES-1").description("M10 bolt")
                .price(new BigDecimal("15.00")).unitOfMeasure("UNIT").alertThreshold(3).active(true).build());

        stubState.fail.set(true);
        vendorService.addVendorProduct(vendor.getId(), VendorProductRequest.builder()
                .productId(product.getId()).unitPrice(new BigDecimal("14.0000")).currency("USD")
                .leadTimeDays(5).minOrderQty(1).active(true).build());

        final PurchaseOrderResponse createdPo = purchaseOrderService.create(PurchaseOrderRequest.builder()
                .vendorId(vendor.getId()).currency("USD")
                .lines(List.of(PurchaseOrderLineRequest.builder()
                        .productId(product.getId()).quantity(4).unitPrice(new BigDecimal("14.0000")).build()))
                .build());
        purchaseOrderService.approve(createdPo.getId(), null);
        final PurchaseOrderResponse finalizedPo = purchaseOrderService.finalize(createdPo.getId());
        assertEquals(PurchaseOrderStatus.FINALIZED, finalizedPo.getStatus());
        assertTrue(vendorProductRepository.findByVendorIdAndProductIdAndDeletedFalse(
                vendor.getId(), product.getId()).isPresent());

        awaitStatus(KnowledgeSourceType.VENDOR_CATALOG, vendor.getId(), KnowledgeDocumentStatus.FAILED);
        awaitStatus(KnowledgeSourceType.PURCHASE_ORDER_PRICE, finalizedPo.getId(), KnowledgeDocumentStatus.FAILED);
    }

    @Test
    @DisplayName("Retrieval invoked inside a read-only transaction succeeds and logs rag_queries via REQUIRES_NEW")
    void retrievalInsideReadOnlyTransactionSucceedsAndLogsQuery() {
        final KnowledgeDocumentResponse uploaded = knowledgeDocumentService.upload(KnowledgeUploadRequest.builder()
                .file(new MockMultipartFile("file", "read-only-msa.txt", "text/plain",
                        "1. SLA\nDelivery within 3 business days for SKU-RO-1.".getBytes(StandardCharsets.UTF_8)))
                .sourceType(KnowledgeSourceType.CONTRACT)
                .sku("SKU-RO-1")
                .sourceRefId("RO-CONTRACT-1")
                .build());
        assertEquals(KnowledgeDocumentStatus.READY, uploaded.getStatus());

        final TransactionTemplate readOnlyTx = new TransactionTemplate(transactionManager);
        readOnlyTx.setReadOnly(true);

        final List<VectorSearchResult> hits = readOnlyTx.execute(status -> similaritySearchService.search(
                "SLA delivery",
                new VectorSearchFilter(KnowledgeSourceType.CONTRACT, null, "SKU-RO-1", null, null, 5)));

        assertEquals(1, hits.size());
        assertTrue(hits.getFirst().content().contains("SKU-RO-1"));
        final List<RagQuery> queries = ragQueryRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(0, 10)).getContent();
        assertEquals(1, queries.size());
        assertEquals("SLA delivery", queries.getFirst().getQuestion());
        assertEquals(1, queries.getFirst().getRetrievedChunkIds().size());
    }

    private void awaitStatus(
            final KnowledgeSourceType sourceType,
            final String sourceRefId,
            final KnowledgeDocumentStatus expectedStatus) throws InterruptedException {
        final long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            final KnowledgeDocument doc = knowledgeDocumentRepository
                    .findBySourceTypeAndSourceRefIdAndDeletedFalse(sourceType, sourceRefId).orElse(null);
            if (doc != null && doc.getStatus() == expectedStatus) {
                return;
            }
            Thread.sleep(25);
        }
        throw new AssertionError("Document " + sourceType + "/" + sourceRefId + " did not reach " + expectedStatus);
    }

    private static byte[] createPdf(final String... lines) throws IOException {
        try (PDDocument document = new PDDocument();
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            final PDPage page = new PDPage();
            document.addPage(page);
            try (PDPageContentStream stream = new PDPageContentStream(document, page)) {
                stream.beginText();
                stream.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                stream.setLeading(16f);
                stream.newLineAtOffset(72, 720);
                for (final String line : lines) {
                    stream.showText(line);
                    stream.newLine();
                }
                stream.endText();
            }
            document.save(output);
            return output.toByteArray();
        }
    }

    private void insertTenant(final String id, final String companyCode, final String email) {
        jdbcTemplate.update("INSERT INTO public.tenants (id, deleted, created_at, admin_email, admin_full_name, "
                        + "admin_password, admin_username, company_code, company_name, email, status) "
                        + "VALUES (?, false, now(), ?, 'RAG E2E', 'test-only', ?, ?, 'RAG E2E', ?, 'ACTIVE')",
                id, "admin-" + email, "user-" + companyCode, companyCode, email);
    }

    private void cleanup() {
        jdbcTemplate.execute("DROP SCHEMA IF EXISTS " + SCHEMA_A + " CASCADE");
        jdbcTemplate.execute("DROP SCHEMA IF EXISTS " + SCHEMA_B + " CASCADE");
        jdbcTemplate.update("DELETE FROM public.tenants WHERE id IN (?, ?)", TENANT_A, TENANT_B);
    }

    private void useTenant(final String tenantId, final String schema) {
        TenantContext.setCurrentTenant(tenantId);
        TenantContext.setCurrentSchema(schema);
    }

    static final class StubState {
        final AtomicInteger calls = new AtomicInteger();
        final AtomicBoolean fail = new AtomicBoolean();
        final AtomicBoolean wrongDimension = new AtomicBoolean();

        void reset() {
            calls.set(0);
            fail.set(false);
            wrongDimension.set(false);
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class EmbeddingTestConfig {
        @Bean
        StubState stubState() {
            return new StubState();
        }

        @Bean
        @Primary
        EmbeddingModel testEmbeddingModel() {
            return mock(EmbeddingModel.class);
        }
    }
}
