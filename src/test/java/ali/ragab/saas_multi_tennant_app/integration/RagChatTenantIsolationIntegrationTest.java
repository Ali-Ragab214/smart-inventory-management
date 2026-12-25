package ali.ragab.saas_multi_tennant_app.integration;

import ali.ragab.saas_multi_tennant_app.agents.common.DeterministicLlmGateway;
import ali.ragab.saas_multi_tennant_app.agents.rag.KnowledgeDocumentStatus;
import ali.ragab.saas_multi_tennant_app.agents.rag.KnowledgeSourceType;
import ali.ragab.saas_multi_tennant_app.agents.rag.RagChatService;
import ali.ragab.saas_multi_tennant_app.agents.rag.VectorChunkWrite;
import ali.ragab.saas_multi_tennant_app.agents.rag.VectorStoreRepository;
import ali.ragab.saas_multi_tennant_app.config.TenantContext;
import ali.ragab.saas_multi_tennant_app.entities.KnowledgeDocument;
import ali.ragab.saas_multi_tennant_app.entities.Product;
import ali.ragab.saas_multi_tennant_app.entities.PurchaseOrder;
import ali.ragab.saas_multi_tennant_app.entities.PurchaseOrderLine;
import ali.ragab.saas_multi_tennant_app.entities.PurchaseOrderStatus;
import ali.ragab.saas_multi_tennant_app.entities.Vendor;
import ali.ragab.saas_multi_tennant_app.exceptions.ResourceNotFoundException;
import ali.ragab.saas_multi_tennant_app.repositories.KnowledgeDocumentRepository;
import ali.ragab.saas_multi_tennant_app.repositories.ProductRepository;
import ali.ragab.saas_multi_tennant_app.repositories.PurchaseOrderLineRepository;
import ali.ragab.saas_multi_tennant_app.repositories.PurchaseOrderRepository;
import ali.ragab.saas_multi_tennant_app.repositories.RagQueryRepository;
import ali.ragab.saas_multi_tennant_app.repositories.VendorRepository;
import ali.ragab.saas_multi_tennant_app.requests.RagChatRequest;
import ali.ragab.saas_multi_tennant_app.responses.RagChatResponse;
import ali.ragab.saas_multi_tennant_app.responses.RagQueryHistoryResponse;
import ali.ragab.saas_multi_tennant_app.services.TenantMigrationService;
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
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
        "app.ai.enabled=false",
        "spring.ai.ollama.init.pull-model-strategy=never"
})
@Testcontainers(disabledWithoutDocker = true)
@Import(RagChatTenantIsolationIntegrationTest.EmbeddingTestConfig.class)
class RagChatTenantIsolationIntegrationTest {

    private static final String SCHEMA_A = "tenant_chat_a";
    private static final String SCHEMA_B = "tenant_chat_b";
    private static final String TENANT_A = "chat-tenant-a";
    private static final String TENANT_B = "chat-tenant-b";

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("pgvector/pgvector:pg17");

    @Autowired private TenantMigrationService tenantMigrationService;
    @Autowired private RagChatService ragChatService;
    @Autowired private VectorStoreRepository vectorStoreRepository;
    @Autowired private KnowledgeDocumentRepository knowledgeDocumentRepository;
    @Autowired private RagQueryRepository ragQueryRepository;
    @Autowired private VendorRepository vendorRepository;
    @Autowired private ProductRepository productRepository;
    @Autowired private PurchaseOrderRepository purchaseOrderRepository;
    @Autowired private PurchaseOrderLineRepository purchaseOrderLineRepository;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private CacheManager cacheManager;
    @Autowired private EmbeddingModel embeddingModel;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private ObjectMapper objectMapper;

    @DynamicPropertySource
    static void registerProperties(final DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @BeforeEach
    void setUp() {
        reset(embeddingModel);
        doAnswer(invocation -> embedForText(invocation.getArgument(0)))
                .when(embeddingModel).embed(anyString());
        recreateTenant(TENANT_A, "chat_a", SCHEMA_A);
        recreateTenant(TENANT_B, "chat_b", SCHEMA_B);
    }

    @AfterEach
    void tearDown() {
        TenantContext.clearCurrentTenant();
    }

    @Test
    @DisplayName("Answers last-paid price with exact SQL value, citation, single audit row, and isolates across tenants")
    void endToEndGroundedPriceLookupAndTenantIsolation() {
        final SeedData seed = seedTenantA();

        useTenant(TENANT_A, SCHEMA_A);
        final RagChatResponse response = ragChatService.chat(RagChatRequest.builder()
                .question("What did we last pay Acme Supply for SKU-118?")
                .build());

        assertTrue(response.isGrounded());
        assertNotNull(response.getQueryId());
        assertNotNull(response.getExactLastPrice());
        assertEquals(0, new BigDecimal("14.2500").compareTo(response.getExactLastPrice().getUnitPrice()));
        assertEquals("PO-2026-OLDER-FINALIZED-LATER", response.getExactLastPrice().getPoReference());
        assertEquals("USD", response.getExactLastPrice().getCurrency());
        assertEquals(1, response.getSources().size());
        assertEquals(seed.acmeDocId(), response.getSources().getFirst().getDocumentId());
        assertTrue(response.getAnswer().contains("14.2500 USD"));
        assertTrue(response.getAnswer().contains("[1]"));

        // Verify exactly one rag_queries audit record was written with the final answer and model.
        final var page = ragQueryRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(0, 10));
        assertEquals(1, page.getTotalElements());
        assertEquals(DeterministicLlmGateway.MODEL_NAME, page.getContent().getFirst().getModel());
        assertEquals(response.getAnswer(), page.getContent().getFirst().getAnswer());

        // Cross-tenant check: Tenant B cannot retrieve Tenant A's chunks, exact price, or chat history.
        useTenant(TENANT_B, SCHEMA_B);
        final RagChatResponse tenantBChat = ragChatService.chat(RagChatRequest.builder()
                .question("What did we last pay Acme Supply for SKU-118?")
                .build());
        assertFalse(tenantBChat.isGrounded());
        assertTrue(tenantBChat.getSources().isEmpty());
        assertNull(tenantBChat.getExactLastPrice());
        assertThrows(ResourceNotFoundException.class, () -> ragChatService.getById(response.getQueryId()));
        assertEquals(1, ragChatService.getHistory(0, 10).getTotalElements()); // only Tenant B's own query

        // Soft-deleting the source document must not break history lookup in Tenant A.
        useTenant(TENANT_A, SCHEMA_A);
        new TransactionTemplate(transactionManager).executeWithoutResult(status ->
                knowledgeDocumentRepository.deleteById(seed.acmeDocId()));
        final RagQueryHistoryResponse detail = ragChatService.getById(response.getQueryId());
        assertEquals(response.getQueryId(), detail.getQueryId());
        assertTrue(detail.getSources().isEmpty());
    }

    @Test
    @DisplayName("Refuses unrelated below-threshold questions even when vendor and SKU exist")
    void refusesUnrelatedQuestionBelowSimilarityThreshold() {
        seedTenantA();
        useTenant(TENANT_A, SCHEMA_A);

        final RagChatResponse response = ragChatService.chat(RagChatRequest.builder()
                .question("unrelated weather forecast question")
                .vendorId(null)
                .sku("SKU-118")
                .build());

        assertFalse(response.isGrounded());
        assertTrue(response.getSources().isEmpty());
        assertNull(response.getExactLastPrice());
        assertEquals(DeterministicLlmGateway.NO_INFORMATION_ANSWER, response.getAnswer());
    }

    @Test
    @DisplayName("Purchase history ordering prefers latest finalizedAt over earlier createdAt")
    void purchaseHistoryOrdersByBusinessTimestamp() {
        final SeedData seed = seedTenantA();
        useTenant(TENANT_A, SCHEMA_A);

        final List<PurchaseOrderLine> history = purchaseOrderLineRepository.findPriceHistory(
                seed.acmeVendorId(), seed.productId(),
                List.of(PurchaseOrderStatus.APPROVED, PurchaseOrderStatus.FINALIZED));

        assertEquals(2, history.size());
        assertEquals("PO-2026-OLDER-FINALIZED-LATER", history.getFirst().getPurchaseOrder().getReference());
        assertEquals(0, new BigDecimal("14.2500").compareTo(history.getFirst().getUnitPrice()));
    }

    private SeedData seedTenantA() {
        useTenant(TENANT_A, SCHEMA_A);
        final TransactionTemplate tx = new TransactionTemplate(transactionManager);
        return tx.execute(status -> {
            final Vendor acme = vendorRepository.save(Vendor.builder()
                    .name("Acme Supply")
                    .code("ACME")
                    .currency("USD")
                    .active(true)
                    .build());
            final Vendor other = vendorRepository.save(Vendor.builder()
                    .name("Beta Corp")
                    .code("BETA")
                    .currency("USD")
                    .active(true)
                    .build());
            final Product sku118 = productRepository.save(Product.builder()
                    .name("Widget 118")
                    .reference("SKU-118")
                    .alertThreshold(10)
                    .price(new BigDecimal("15.00"))
                    .active(true)
                    .build());

            // PO created earlier, finalized LATER (must win).
            final PurchaseOrder poWinner = purchaseOrderRepository.save(PurchaseOrder.builder()
                    .reference("PO-2026-OLDER-FINALIZED-LATER")
                    .vendor(acme)
                    .status(PurchaseOrderStatus.FINALIZED)
                    .currency("USD")
                    .subtotal(new BigDecimal("142.50"))
                    .total(new BigDecimal("142.50"))
                    .finalizedAt(LocalDateTime.of(2026, 3, 15, 12, 0))
                    .build());
            purchaseOrderLineRepository.save(PurchaseOrderLine.builder()
                    .purchaseOrder(poWinner)
                    .product(sku118)
                    .quantity(10)
                    .unitPrice(new BigDecimal("14.2500"))
                    .lineTotal(new BigDecimal("142.50"))
                    .build());

            // PO created later, finalized EARLIER (must lose).
            final PurchaseOrder poOlderFinalized = purchaseOrderRepository.save(PurchaseOrder.builder()
                    .reference("PO-2026-NEWER-FINALIZED-EARLIER")
                    .vendor(acme)
                    .status(PurchaseOrderStatus.FINALIZED)
                    .currency("USD")
                    .subtotal(new BigDecimal("199.00"))
                    .total(new BigDecimal("199.00"))
                    .finalizedAt(LocalDateTime.of(2026, 2, 1, 9, 0))
                    .build());
            purchaseOrderLineRepository.save(PurchaseOrderLine.builder()
                    .purchaseOrder(poOlderFinalized)
                    .product(sku118)
                    .quantity(10)
                    .unitPrice(new BigDecimal("19.9000"))
                    .lineTotal(new BigDecimal("199.00"))
                    .build());

            final KnowledgeDocument acmeDoc = knowledgeDocumentRepository.saveAndFlush(KnowledgeDocument.builder()
                    .sourceType(KnowledgeSourceType.PURCHASE_ORDER_PRICE)
                    .sourceRefId(poWinner.getId() + ":line1")
                    .vendorId(acme.getId())
                    .sku("SKU-118")
                    .title("PO-2026-OLDER-FINALIZED-LATER SKU-118")
                    .content("Acme Supply SKU-118 unit price 14.2500 USD on PO-2026-OLDER-FINALIZED-LATER")
                    .contentHash("hash-acme")
                    .docDate(LocalDate.of(2026, 3, 15))
                    .status(KnowledgeDocumentStatus.READY)
                    .metadata(objectMapper.createObjectNode())
                    .build());

            final KnowledgeDocument otherDoc = knowledgeDocumentRepository.saveAndFlush(KnowledgeDocument.builder()
                    .sourceType(KnowledgeSourceType.PURCHASE_ORDER_PRICE)
                    .sourceRefId("beta:line1")
                    .vendorId(other.getId())
                    .sku("SKU-118")
                    .title("Beta Corp SKU-118")
                    .content("Beta Corp SKU-118 unit price 99.0000 USD")
                    .contentHash("hash-beta")
                    .docDate(LocalDate.of(2026, 3, 10))
                    .status(KnowledgeDocumentStatus.READY)
                    .metadata(objectMapper.createObjectNode())
                    .build());

            vectorStoreRepository.insert(new VectorChunkWrite(
                    acmeDoc.getId(), 0,
                    acmeDoc.getContent(), 12, KnowledgeSourceType.PURCHASE_ORDER_PRICE, unitVector(0)));
            vectorStoreRepository.insert(new VectorChunkWrite(
                    otherDoc.getId(), 0,
                    otherDoc.getContent(), 10, KnowledgeSourceType.PURCHASE_ORDER_PRICE, unitVector(0)));

            return new SeedData(acme.getId(), sku118.getId(), acmeDoc.getId());
        });
    }

    private float[] embedForText(final String text) {
        if (text != null && text.toLowerCase().contains("unrelated")) {
            return unitVector(1); // orthogonal => similarity = 0.0 < 0.55
        }
        return unitVector(0); // identical => similarity = 1.0 >= 0.55
    }

    private static float[] unitVector(final int index) {
        final float[] v = new float[768];
        v[index] = 1.0f;
        return v;
    }

    private void useTenant(final String tenantId, final String schema) {
        TenantContext.setCurrentTenant(tenantId);
        TenantContext.setCurrentSchema(schema);
    }

    private void recreateTenant(final String tenantId, final String companyCode, final String schema) {
        jdbcTemplate.execute("DROP SCHEMA IF EXISTS \"" + schema + "\" CASCADE");
        jdbcTemplate.update("DELETE FROM public.tenants WHERE id = ? OR company_code = ?", tenantId, companyCode);
        jdbcTemplate.update("INSERT INTO public.tenants (id, deleted, created_at, admin_email, admin_full_name, "
                        + "admin_password, admin_username, company_code, company_name, email, status) "
                        + "VALUES (?, false, now(), ?, 'RAG Chat Test', 'test-only', ?, ?, 'RAG Chat Test', ?, 'ACTIVE')",
                tenantId, "admin-" + companyCode + "@example.com", "user-" + companyCode,
                companyCode, companyCode + "@example.com");
        final var cache = cacheManager.getCache("tenantSchemas");
        if (cache != null) {
            cache.evict(tenantId);
        }
        jdbcTemplate.execute("CREATE SCHEMA \"" + schema + "\"");
        tenantMigrationService.migrateSchema(schema);
    }

    private record SeedData(String acmeVendorId, String productId, String acmeDocId) {
    }

    @TestConfiguration
    static class EmbeddingTestConfig {
        @Bean
        @Primary
        EmbeddingModel stubEmbeddingModel() {
            return mock(EmbeddingModel.class);
        }
    }
}
