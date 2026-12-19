package ali.ragab.saas_multi_tennant_app.agents.rag;

import ali.ragab.saas_multi_tennant_app.config.TenantContext;
import ali.ragab.saas_multi_tennant_app.entities.KnowledgeDocument;
import ali.ragab.saas_multi_tennant_app.entities.MovementReason;
import ali.ragab.saas_multi_tennant_app.entities.Product;
import ali.ragab.saas_multi_tennant_app.entities.PurchaseOrder;
import ali.ragab.saas_multi_tennant_app.entities.PurchaseOrderLine;
import ali.ragab.saas_multi_tennant_app.entities.PurchaseOrderSource;
import ali.ragab.saas_multi_tennant_app.entities.PurchaseOrderStatus;
import ali.ragab.saas_multi_tennant_app.entities.StockBalance;
import ali.ragab.saas_multi_tennant_app.entities.TypeMvt;
import ali.ragab.saas_multi_tennant_app.entities.Vendor;
import ali.ragab.saas_multi_tennant_app.entities.VendorProduct;
import ali.ragab.saas_multi_tennant_app.exceptions.ConflictException;
import ali.ragab.saas_multi_tennant_app.exceptions.ResourceNotFoundException;
import ali.ragab.saas_multi_tennant_app.events.KnowledgeStockReportChangedEvent;
import ali.ragab.saas_multi_tennant_app.repositories.KnowledgeDocumentRepository;
import ali.ragab.saas_multi_tennant_app.repositories.ProductRepository;
import ali.ragab.saas_multi_tennant_app.repositories.StockBalanceRepository;
import ali.ragab.saas_multi_tennant_app.repositories.PurchaseOrderLineRepository;
import ali.ragab.saas_multi_tennant_app.repositories.PurchaseOrderRepository;
import ali.ragab.saas_multi_tennant_app.repositories.VendorProductRepository;
import ali.ragab.saas_multi_tennant_app.repositories.VendorRepository;
import ali.ragab.saas_multi_tennant_app.requests.PurchaseOrderLineRequest;
import ali.ragab.saas_multi_tennant_app.requests.PurchaseOrderRequest;
import ali.ragab.saas_multi_tennant_app.requests.StockMovementRequest;
import ali.ragab.saas_multi_tennant_app.requests.VendorProductRequest;
import ali.ragab.saas_multi_tennant_app.responses.PurchaseOrderResponse;
import ali.ragab.saas_multi_tennant_app.services.TenantMigrationService;
import ali.ragab.saas_multi_tennant_app.services.PurchaseOrderService;
import ali.ragab.saas_multi_tennant_app.services.StockLedgerService;
import ali.ragab.saas_multi_tennant_app.services.VendorService;
import ali.ragab.saas_multi_tennant_app.events.KnowledgeVendorCatalogChangedEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.task.TaskExecutor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;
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
@Import(KnowledgeRagPersistenceIntegrationTest.EmbeddingTestConfiguration.class)
class KnowledgeRagPersistenceIntegrationTest {

    private static final String SCHEMA_A = "tenant_rag_test_a";
    private static final String SCHEMA_B = "tenant_rag_test_b";
    private static final String TENANT_A = "rag-test-tenant-a";
    private static final String TENANT_B = "rag-test-tenant-b";
    private static final String TENANT_C = "rag-test-tenant-c";

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("pgvector/pgvector:pg17");

    @Autowired private TenantMigrationService tenantMigrationService;
    @Autowired private KnowledgeDocumentRepository documentRepository;
    @Autowired private VectorStoreRepository vectorStoreRepository;
    @Autowired private KnowledgeIngestionAttemptService attemptService;
    @Autowired private KnowledgeIngestionFailureRecorder failureRecorder;
    @Autowired private KnowledgeIngestionTransactionService ingestionTransactionService;
    @Autowired private KnowledgeIngestionService ingestionService;
    @Autowired private KnowledgeSourceSnapshotService sourceSnapshotService;
    @Autowired private KnowledgeStockReportReconciliationScheduler stockReportScheduler;
    @Autowired private KnowledgeSourceDocumentLifecycleService sourceDocumentLifecycle;
    @Autowired private VendorRepository vendorRepository;
    @Autowired private ProductRepository productRepository;
    @Autowired private StockBalanceRepository stockBalanceRepository;
    @Autowired private VendorProductRepository vendorProductRepository;
    @Autowired private PurchaseOrderRepository purchaseOrderRepository;
    @Autowired private PurchaseOrderLineRepository purchaseOrderLineRepository;
    @Autowired private VendorService vendorService;
    @Autowired private PurchaseOrderService purchaseOrderService;
    @Autowired private StockLedgerService stockLedgerService;
    @Autowired private ApplicationEventPublisher eventPublisher;
    @Autowired private TaskExecutor knowledgeIngestionExecutor;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private EmbeddingModel embeddingModel;
    @Autowired private EmbeddingState embeddingState;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private org.springframework.cache.CacheManager cacheManager;

    private TransactionTemplate transactions;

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
        embeddingState.reset();
        doAnswer(invocation -> {
            embeddingState.calls.incrementAndGet();
            final String text = invocation.getArgument(0, String.class);
            embeddingState.observedSchema.set(TenantContext.getCurrentSchema());
            final CountDownLatch entered = embeddingState.entered.get();
            if (entered != null) {
                entered.countDown();
            }
            final CountDownLatch release = embeddingState.release.get();
            if (release != null && !release.await(15, TimeUnit.SECONDS)) {
                throw new IllegalStateException("test embedding release timed out");
            }
            if (embeddingState.fail.get()) {
                throw new IllegalStateException("test provider failure with private details");
            }
            return vectorFor(text.hashCode() & 1);
        }).when(embeddingModel).embed(anyString());

        dropSchemasAndTenants();
        jdbcTemplate.execute("CREATE SCHEMA " + SCHEMA_A);
        jdbcTemplate.execute("CREATE SCHEMA " + SCHEMA_B);
        tenantMigrationService.migrateSchema(SCHEMA_A);
        tenantMigrationService.migrateSchema(SCHEMA_B);
        insertTenant(TENANT_A, "rag_test_a", "rag-test-a@example.com");
        insertTenant(TENANT_B, "rag_test_b", "rag-test-b@example.com");
        cacheManager.getCache("tenantSchemas").clear();
        transactions = new TransactionTemplate(transactionManager);
        useTenantA();
    }

    @AfterEach
    void tearDown() {
        TenantContext.clearCurrentTenant();
        dropSchemasAndTenants();
        cacheManager.getCache("tenantSchemas").clear();
    }

    @Test
    @DisplayName("tenant Flyway V1-V10 histories and pgvector setup are isolated and repeat-validatable")
    void tenantMigrationsApplyIndependentlyThroughV10() throws IOException, NoSuchAlgorithmException {
        final List<String> expected = java.util.stream.IntStream.rangeClosed(1, 10)
                .mapToObj(Integer::toString).toList();
        assertEquals(expected, migrationVersions(SCHEMA_A));
        assertEquals(expected, migrationVersions(SCHEMA_B));

        assertEquals("vector", jdbcTemplate.queryForObject(
                "SELECT extname FROM pg_extension WHERE extname = 'vector'", String.class));
        assertEquals("vector(768)", jdbcTemplate.queryForObject(
                "SELECT format_type(atttypid, atttypmod) FROM pg_attribute "
                        + "WHERE attrelid = ?::regclass AND attname = 'embedding'",
                String.class, SCHEMA_A + ".knowledge_chunks"));
        assertEquals(0, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM " + SCHEMA_B + ".knowledge_documents", Integer.class));

        tenantMigrationService.migrateSchema(SCHEMA_A);
        tenantMigrationService.migrateSchema(SCHEMA_B);
        assertEquals(expected, migrationVersions(SCHEMA_A));
        assertEquals(expected, migrationVersions(SCHEMA_B));

        final byte[] migration = Files.readAllBytes(Path.of(
                "src/main/resources/db/migration/tenant/V9__rag_knowledge.sql"));
        assertEquals("529d3decb9b684328975bee0c017723376f5d76c0599f4d1db93525f6a5a242d",
                HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(migration)));
    }

    @Test
    @DisplayName("KnowledgeDocument versions increment and stale update/delete cannot soft-delete newer state")
    void optimisticVersioningAndVersionAwareSoftDelete() {
        final KnowledgeDocument created = createDocument(KnowledgeSourceType.CONTRACT, "contract-version");
        final long initialVersion = created.getVersion();
        assertEquals(0L, initialVersion);

        final KnowledgeDocument staleCopy = loadDetached(created.getId());
        final KnowledgeDocument currentCopy = loadDetached(created.getId());
        currentCopy.setTitle("current title");
        documentRepository.saveAndFlush(currentCopy);
        final long currentVersion = versionInDatabase(SCHEMA_A, created.getId());
        assertEquals(initialVersion + 1, currentVersion);

        staleCopy.setTitle("stale title");
        assertThrows(ObjectOptimisticLockingFailureException.class,
                () -> documentRepository.saveAndFlush(staleCopy));
        assertThrows(ObjectOptimisticLockingFailureException.class,
                () -> documentRepository.delete(staleCopy));
        assertEquals("current title", titleInDatabase(SCHEMA_A, created.getId()));
        assertFalse(isDeleted(SCHEMA_A, created.getId()));

        final KnowledgeDocument current = loadDetached(created.getId());
        final long versionBeforeDelete = current.getVersion();
        documentRepository.delete(current);
        assertTrue(isDeleted(SCHEMA_A, created.getId()));
        assertEquals(versionBeforeDelete + 1, versionInDatabase(SCHEMA_A, created.getId()));
        assertTrue(documentRepository.findByIdAndDeletedFalse(created.getId()).isEmpty());
    }

    @Test
    @DisplayName("JPA and JDBC work in one transaction and replacement failure restores old chunks and document state")
    void jpaJdbcReplacementIsAtomicAndMandatory() {
        final KnowledgeDocument document = createDocument(KnowledgeSourceType.CONTRACT, "contract-atomic");
        replace(document.getId(), KnowledgeSourceType.CONTRACT,
                List.of(write(document.getId(), 0, "original chunk", axisVector(0))));
        final StoredChunk original = chunks(SCHEMA_A, document.getId()).getFirst();

        assertThrows(IllegalTransactionStateException.class,
                () -> vectorStoreRepository.replaceActiveDocumentChunks(document.getId(),
                        KnowledgeSourceType.CONTRACT,
                        List.of(write(document.getId(), 0, "outside transaction", axisVector(0)))));

        final List<VectorChunkWrite> duplicateIndexes = List.of(
                write(document.getId(), 0, "first", axisVector(0)),
                write(document.getId(), 0, "duplicate", axisVector(1)));
        assertThrows(RuntimeException.class, () -> transactions.execute(status -> {
            vectorStoreRepository.replaceActiveDocumentChunks(document.getId(),
                    KnowledgeSourceType.CONTRACT, duplicateIndexes);
            return null;
        }));
        assertEquals(original, chunks(SCHEMA_A, document.getId()).getFirst());

        createFailSecondChunkTrigger(SCHEMA_A);
        assertThrows(RuntimeException.class, () -> transactions.execute(status -> {
            final KnowledgeDocument managed = documentRepository.findByIdAndDeletedFalse(document.getId()).orElseThrow();
            managed.setTitle("must rollback");
            documentRepository.saveAndFlush(managed);
            vectorStoreRepository.replaceActiveDocumentChunks(document.getId(), KnowledgeSourceType.CONTRACT,
                    List.of(write(document.getId(), 0, "partially inserted", axisVector(0)),
                            write(document.getId(), 1, "trigger fails here", axisVector(1))));
            managed.setStatus(KnowledgeDocumentStatus.READY);
            return null;
        }));

        assertEquals("Contract contract-atomic", titleInDatabase(SCHEMA_A, document.getId()));
        assertEquals(List.of(original), chunks(SCHEMA_A, document.getId()));
    }

    @Test
    @DisplayName("replacement rejects invalid parents and soft deletion hides but does not physically delete chunks")
    void replacementPreconditionsAndSoftDeleteVisibility() {
        final KnowledgeDocument document = createDocument(KnowledgeSourceType.CONTRACT, "contract-delete");
        replace(document.getId(), KnowledgeSourceType.CONTRACT,
                List.of(write(document.getId(), 0, "still historical", axisVector(0))));

        final String missingId = UUID.randomUUID().toString();
        assertThrows(ali.ragab.saas_multi_tennant_app.exceptions.ResourceNotFoundException.class,
                () -> replace(missingId, KnowledgeSourceType.CONTRACT,
                        List.of(writeAs(missingId, 0, "missing parent", KnowledgeSourceType.CONTRACT,
                                axisVector(0)))));
        assertThrows(ConflictException.class,
                () -> replace(document.getId(), KnowledgeSourceType.VENDOR_CATALOG,
                        List.of(writeAs(document.getId(), 0, "wrong source", KnowledgeSourceType.VENDOR_CATALOG,
                                axisVector(0)))));

        final KnowledgeDocument current = loadDetached(document.getId());
        documentRepository.delete(current);
        assertEquals(1, chunks(SCHEMA_A, document.getId()).size());
        assertTrue(vectorStoreRepository.search(axisVector(0), VectorSearchFilter.defaults()).isEmpty());
        assertThrows(ali.ragab.saas_multi_tennant_app.exceptions.ResourceNotFoundException.class,
                () -> replace(document.getId(), KnowledgeSourceType.CONTRACT,
                        List.of(writeAs(document.getId(), 0, "deleted parent", KnowledgeSourceType.CONTRACT,
                                axisVector(0)))));
    }

    @Test
    @DisplayName("similarity, metadata filters and replacement stay inside the active tenant schema")
    void similarityAndReplacementAreTenantIsolated() {
        final KnowledgeDocument documentA = createCatalogDocument("catalog-a", "vendor-a", "SKU-A");
        final String idA = documentA.getId();
        replace(idA, KnowledgeSourceType.VENDOR_CATALOG,
                List.of(write(idA, 0, "aligned catalog chunk", axisVector(0)),
                        write(idA, 1, "orthogonal catalog chunk", axisVector(1))));

        useTenantB();
        final KnowledgeDocument documentB = createCatalogDocument("catalog-b", "vendor-b", "SKU-B");
        final String idB = documentB.getId();
        replace(idB, KnowledgeSourceType.VENDOR_CATALOG,
                List.of(write(idB, 0, "tenant B chunk", axisVector(0))));

        useTenantA();
        final List<VectorSearchResult> results = vectorStoreRepository.search(axisVector(0),
                new VectorSearchFilter(null, null, null, null, null, 10));
        assertEquals(2, results.size());
        assertEquals("aligned catalog chunk", results.getFirst().content());
        assertEquals(0.0d, results.getFirst().cosineDistance(), 0.00001d);
        assertEquals(idA, results.getFirst().documentId());

        final List<VectorSearchResult> filtered = vectorStoreRepository.search(axisVector(0),
                new VectorSearchFilter(KnowledgeSourceType.VENDOR_CATALOG, "vendor-a", "SKU-A",
                        java.time.LocalDate.of(2026, 1, 1), java.time.LocalDate.of(2026, 12, 31), 5));
        assertEquals(2, filtered.size());
        assertTrue(filtered.stream().allMatch(row -> row.vendorId().equals("vendor-a") && row.sku().equals("SKU-A")));

        final List<StoredChunk> tenantBChunksBefore = chunks(SCHEMA_B, idB);
        replace(idA, KnowledgeSourceType.VENDOR_CATALOG,
                List.of(write(idA, 0, "tenant A replacement", axisVector(0))));
        assertEquals(tenantBChunksBefore, chunks(SCHEMA_B, idB));

        useTenantB();
        assertEquals(List.of("tenant B chunk"), vectorStoreRepository.search(axisVector(0), null)
                .stream().map(VectorSearchResult::content).toList());
    }

    @Test
    @DisplayName("a later attempt wins and stale completion and failure cannot alter its READY state")
    void latestAttemptWinsAcrossIndependentTransactions() throws Exception {
        final KnowledgeDocument document = createDocument(KnowledgeSourceType.CONTRACT, "contract-attempts");
        final CountDownLatch attemptAStarted = new CountDownLatch(1);
        final CountDownLatch allowAttemptAToComplete = new CountDownLatch(1);
        final AtomicReference<KnowledgeIngestionAttempt> attemptARef = new AtomicReference<>();
        final AtomicReference<Throwable> attemptAFailure = new AtomicReference<>();
        final AtomicReference<Boolean> staleFailureRecorded = new AtomicReference<>();
        final ExecutorService worker = Executors.newSingleThreadExecutor();

        try {
            final Future<?> attemptAWork = worker.submit(() -> {
                useTenantA();
                try {
                    final KnowledgeIngestionAttempt attemptA = attemptService.beginAttempt(
                            document.getId(), KnowledgeSourceType.CONTRACT);
                    attemptARef.set(attemptA);
                    attemptAStarted.countDown();
                    if (!allowAttemptAToComplete.await(10, TimeUnit.SECONDS)) {
                        throw new AssertionError("Attempt A was not released");
                    }
                    try {
                        final String oldContent = "older attempt content";
                        ingestionTransactionService.completeAttempt(attemptA, oldContent,
                                KnowledgeContentHash.sha256(oldContent),
                                List.of(write(document.getId(), 0, oldContent, axisVector(1))));
                        attemptAFailure.set(new AssertionError("Stale attempt unexpectedly completed"));
                    } catch (final RuntimeException failure) {
                        attemptAFailure.set(failure);
                    }
                    staleFailureRecorded.set(failureRecorder.recordAttemptFailure(attemptA, "stale failure"));
                } catch (final InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new RuntimeException(interrupted);
                } finally {
                    TenantContext.clearCurrentTenant();
                }
            });

            assertTrue(attemptAStarted.await(10, TimeUnit.SECONDS));
            final KnowledgeIngestionAttempt attemptB = attemptService.beginAttempt(
                    document.getId(), KnowledgeSourceType.CONTRACT);
            final String newContent = "newer attempt content";
            ingestionTransactionService.completeAttempt(attemptB, newContent,
                    KnowledgeContentHash.sha256(newContent),
                    List.of(write(document.getId(), 0, newContent, axisVector(0))));

            allowAttemptAToComplete.countDown();
            attemptAWork.get(10, TimeUnit.SECONDS);
            assertInstanceOf(ConflictException.class, attemptAFailure.get());
            assertEquals(Boolean.FALSE, staleFailureRecorded.get());
        } finally {
            allowAttemptAToComplete.countDown();
            worker.shutdownNow();
            TenantContext.clearCurrentTenant();
        }

        useTenantA();
        final KnowledgeDocument persisted = loadDetached(document.getId());
        assertEquals(KnowledgeDocumentStatus.READY, persisted.getStatus());
        assertEquals(KnowledgeContentHash.sha256("newer attempt content"), persisted.getContentHash());
        assertEquals(List.of("newer attempt content"), chunks(SCHEMA_A, document.getId()).stream()
                .map(StoredChunk::content).toList());
        assertNotNull(attemptARef.get());
    }

    @Test
    @DisplayName("unchanged content avoids embedding and replacement; failed re-ingestion preserves last good chunks")
    void unchangedContentAndFailureRecovery() {
        final KnowledgeDocument document = createDocument(KnowledgeSourceType.CONTRACT, "contract-retry");
        final var initialChunk = new ali.ragab.saas_multi_tennant_app.agents.rag.ingest.ChunkResult(
                "Original clause", 0, 2, KnowledgeSourceType.CONTRACT, null, null, null);
        ingestionService.ingestPreparedDocument(document.getId(), " Original clause\r\n", List.of(initialChunk));
        final List<StoredChunk> originalChunks = chunks(SCHEMA_A, document.getId());
        final String originalHash = documentRepository.findByIdAndDeletedFalse(document.getId())
                .orElseThrow().getContentHash();
        final int afterFirstIngestion = embeddingState.calls.get();

        ingestionService.ingestPreparedDocument(document.getId(), "Original clause", List.of(initialChunk));
        assertEquals(afterFirstIngestion, embeddingState.calls.get());
        assertEquals(originalChunks, chunks(SCHEMA_A, document.getId()));

        embeddingState.fail.set(true);
        final var changedChunk = new ali.ragab.saas_multi_tennant_app.agents.rag.ingest.ChunkResult(
                "Changed clause", 0, 2, KnowledgeSourceType.CONTRACT, null, null, null);
        assertThrows(RuntimeException.class,
                () -> ingestionService.ingestPreparedDocument(document.getId(), "Changed clause", List.of(changedChunk)));
        assertEquals(KnowledgeDocumentStatus.FAILED,
                documentRepository.findByIdAndDeletedFalse(document.getId()).orElseThrow().getStatus());
        assertEquals(originalHash,
                documentRepository.findByIdAndDeletedFalse(document.getId()).orElseThrow().getContentHash());
        assertEquals(originalChunks, chunks(SCHEMA_A, document.getId()));

        embeddingState.fail.set(false);
        ingestionService.ingestPreparedDocument(document.getId(), "Changed clause", List.of(changedChunk));
        final KnowledgeDocument recovered = documentRepository.findByIdAndDeletedFalse(document.getId()).orElseThrow();
        assertEquals(KnowledgeDocumentStatus.READY, recovered.getStatus());
        assertNotEquals(originalHash, recovered.getContentHash());
        assertEquals(List.of("Changed clause"), chunks(SCHEMA_A, document.getId()).stream()
                .map(StoredChunk::content).toList());
    }

    @Test
    @DisplayName("vendor snapshots include inactive rows and stale catalog payloads cannot replace current chunks")
    void vendorSnapshotFingerprintAndStalePayloadProtection() {
        final Vendor vendor = vendorRepository.saveAndFlush(Vendor.builder()
                .name("Snapshot Vendor").code("SNAP-V").currency("USD").active(true).build());
        final Product activeProduct = createProduct("Active product", "SKU-ACTIVE");
        final Product inactiveProduct = createProduct("Inactive product", "SKU-INACTIVE");
        final VendorProduct activeEntry = vendorProductRepository.saveAndFlush(VendorProduct.builder()
                .vendor(vendor).product(activeProduct).unitPrice(new BigDecimal("12.3400"))
                .currency("USD").minOrderQty(2).leadTimeDays(3).active(true)
                .validFrom(LocalDate.of(2026, 1, 1)).build());
        vendorProductRepository.saveAndFlush(VendorProduct.builder()
                .vendor(vendor).product(inactiveProduct).unitPrice(new BigDecimal("5.0000"))
                .currency("EUR").minOrderQty(1).active(false).build());

        final KnowledgeSourceSnapshot original = sourceSnapshotService.loadVendorCatalog(vendor.getId());
        final KnowledgeSourceSnapshot repeated = sourceSnapshotService.loadVendorCatalog(vendor.getId());
        assertEquals(original.fingerprint(), repeated.fingerprint());
        assertEquals(List.of(0, 1), original.chunks().stream().map(chunk -> chunk.chunkIndex()).toList());
        assertTrue(original.chunks().stream().anyMatch(chunk -> chunk.content().contains("Catalog entry active: false")));
        assertTrue(original.chunks().stream().anyMatch(chunk -> chunk.content().contains("Catalog entry active: true")));

        final String documentId = sourceDocumentLifecycle.findOrCreate(original);
        ingestionService.ingestSourceSnapshot(documentId, original);
        final List<StoredChunk> previousChunks = chunks(SCHEMA_A, documentId);
        final String previousHash = documentRepository.findByIdAndDeletedFalse(documentId)
                .orElseThrow().getContentHash();

        final VendorProduct changedEntry = vendorProductRepository.findById(activeEntry.getId()).orElseThrow();
        changedEntry.setUnitPrice(new BigDecimal("99.9900"));
        vendorProductRepository.saveAndFlush(changedEntry);
        assertThrows(SourceSnapshotSupersededException.class,
                () -> ingestionService.ingestSourceSnapshot(documentId, original));

        final KnowledgeDocument afterStaleAttempt = documentRepository.findByIdAndDeletedFalse(documentId).orElseThrow();
        assertEquals(KnowledgeDocumentStatus.READY, afterStaleAttempt.getStatus());
        assertEquals(previousHash, afterStaleAttempt.getContentHash());
        assertEquals(previousChunks, chunks(SCHEMA_A, documentId));

        final KnowledgeSourceSnapshot current = sourceSnapshotService.loadVendorCatalog(vendor.getId());
        ingestionService.ingestSourceSnapshot(documentId, current);
        assertTrue(chunks(SCHEMA_A, documentId).stream().anyMatch(chunk ->
                chunk.content().contains("Vendor price: 99.9900 USD")));
    }

    @Test
    @DisplayName("PO snapshots fingerprint price fields but ignore received quantity")
    void purchaseOrderSnapshotPriceAndReceivedQuantityBehavior() {
        final Vendor vendor = vendorRepository.saveAndFlush(Vendor.builder()
                .name("PO Snapshot Vendor").code("SNAP-PO-V").currency("EUR").active(true).build());
        final Product product = createProduct("PO snapshot product", "SKU-PO");
        final PurchaseOrder order = PurchaseOrder.builder()
                .reference("PO-SNAPSHOT-1")
                .vendor(vendor)
                .status(PurchaseOrderStatus.FINALIZED)
                .source(PurchaseOrderSource.MANUAL)
                .currency("EUR")
                .subtotal(new BigDecimal("24.68"))
                .total(new BigDecimal("24.68"))
                .finalizedAt(LocalDateTime.of(2026, 3, 4, 9, 30))
                .build();
        final PurchaseOrderLine line = PurchaseOrderLine.builder()
                .product(product).quantity(2).unitPrice(new BigDecimal("12.3400"))
                .lineTotal(new BigDecimal("24.68")).receivedQuantity(0).build();
        order.addLine(line);
        final PurchaseOrder savedOrder = purchaseOrderRepository.saveAndFlush(order);

        final KnowledgeSourceSnapshot original = sourceSnapshotService.loadPurchaseOrder(savedOrder.getId());
        assertEquals(1, original.chunks().size());
        assertTrue(original.chunks().getFirst().content().contains("Quantity: 2"));
        assertTrue(original.chunks().getFirst().content().contains("Unit price: 12.3400 EUR"));
        assertTrue(original.chunks().getFirst().content().contains("Finalized date: 2026-03-04"));
        final String documentId = sourceDocumentLifecycle.findOrCreate(original);
        ingestionService.ingestSourceSnapshot(documentId, original);
        final List<StoredChunk> indexed = chunks(SCHEMA_A, documentId);
        final String hash = documentRepository.findByIdAndDeletedFalse(documentId).orElseThrow().getContentHash();
        final int callsBeforeReceiptChange = embeddingState.calls.get();

        final PurchaseOrderLine storedLine = purchaseOrderLineRepository.findById(line.getId()).orElseThrow();
        storedLine.setReceivedQuantity(1);
        purchaseOrderLineRepository.saveAndFlush(storedLine);
        final KnowledgeSourceSnapshot afterReceipt = sourceSnapshotService.loadPurchaseOrder(savedOrder.getId());
        assertEquals(original.fingerprint(), afterReceipt.fingerprint());
        ingestionService.ingestSourceSnapshot(documentId, afterReceipt);
        assertEquals(callsBeforeReceiptChange, embeddingState.calls.get());
        assertEquals(indexed, chunks(SCHEMA_A, documentId));

        final PurchaseOrderLine repriced = purchaseOrderLineRepository.findById(line.getId()).orElseThrow();
        repriced.setUnitPrice(new BigDecimal("13.0000"));
        repriced.setLineTotal(new BigDecimal("26.00"));
        purchaseOrderLineRepository.saveAndFlush(repriced);
        assertThrows(SourceSnapshotSupersededException.class,
                () -> ingestionService.ingestSourceSnapshot(documentId, afterReceipt));
        final KnowledgeDocument afterStalePrice = documentRepository.findByIdAndDeletedFalse(documentId).orElseThrow();
        assertEquals(KnowledgeDocumentStatus.READY, afterStalePrice.getStatus());
        assertEquals(hash, afterStalePrice.getContentHash());
        assertEquals(indexed, chunks(SCHEMA_A, documentId));
    }

    @Test
    @DisplayName("vendor catalog event runs after commit under the resolved tenant context and cleans worker context")
    void vendorEventAfterCommitAndTenantContextCleanup() throws Exception {
        final Vendor vendor = vendorRepository.saveAndFlush(Vendor.builder()
                .name("Event Vendor").code("EVENT-V").currency("USD").active(true).build());
        final Product product = createProduct("Event product", "SKU-EVENT");

        final CountDownLatch blockerStarted = new CountDownLatch(1);
        final CountDownLatch releaseBlocker = new CountDownLatch(1);
        knowledgeIngestionExecutor.execute(() -> {
            blockerStarted.countDown();
            try {
                if (!releaseBlocker.await(15, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("executor blocker timed out");
                }
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        });
        assertTrue(blockerStarted.await(5, TimeUnit.SECONDS));

        final CountDownLatch embeddingEntered = new CountDownLatch(1);
        embeddingState.entered.set(embeddingEntered);
        try {
            assertThrows(IllegalStateException.class, () -> transactions.execute(status -> {
                vendorService.addVendorProduct(vendor.getId(), VendorProductRequest.builder()
                        .productId(product.getId()).unitPrice(new BigDecimal("7.5000")).currency("USD")
                        .minOrderQty(1).active(true).build());
                throw new IllegalStateException("force business rollback");
            }));
            assertTrue(vendorProductRepository.findByVendorIdAndProductIdAndDeletedFalse(
                    vendor.getId(), product.getId()).isEmpty());
            assertTrue(documentRepository.findBySourceTypeAndSourceRefIdAndDeletedFalse(
                    KnowledgeSourceType.VENDOR_CATALOG, vendor.getId()).isEmpty());
            assertEquals(0, embeddingState.calls.get());

            eventPublisher.publishEvent(new KnowledgeVendorCatalogChangedEvent(TENANT_A, vendor.getId()));
            assertTrue(documentRepository.findBySourceTypeAndSourceRefIdAndDeletedFalse(
                    KnowledgeSourceType.VENDOR_CATALOG, vendor.getId()).isEmpty());
            assertEquals(0, embeddingState.calls.get());

            embeddingState.entered.set(embeddingEntered);
            vendorService.addVendorProduct(vendor.getId(), VendorProductRequest.builder()
                    .productId(product.getId()).unitPrice(new BigDecimal("7.5000")).currency("USD")
                    .minOrderQty(1).active(true).build());
            assertTrue(embeddingEntered.await(10, TimeUnit.SECONDS));
            awaitReady(KnowledgeSourceType.VENDOR_CATALOG, vendor.getId());
            assertEquals(SCHEMA_A, embeddingState.observedSchema.get());

            final java.util.concurrent.CompletableFuture<String> contextAfterTask =
                    new java.util.concurrent.CompletableFuture<>();
            knowledgeIngestionExecutor.execute(() -> contextAfterTask.complete(
                    String.valueOf(TenantContext.getCurrentTenant()) + "/" + TenantContext.getCurrentSchema()));
            assertEquals("null/null", contextAfterTask.get(10, TimeUnit.SECONDS));
        } finally {
            releaseBlocker.countDown();
            embeddingState.entered.set(null);
            embeddingState.release.set(null);
        }
    }

    @Test
    @DisplayName("finalizing a purchase order publishes one tenant-scoped source ingestion handoff")
    void finalizedPurchaseOrderEventProducesReadyDocument() throws Exception {
        final Vendor vendor = vendorRepository.saveAndFlush(Vendor.builder()
                .name("Finalized Vendor").code("FINAL-V").currency("USD").active(true).build());
        final Product product = createProduct("Finalized product", "SKU-FINAL");
        final PurchaseOrderResponseFixture order = createAndFinalizeOrder(vendor, product);

        final CountDownLatch embeddingEntered = new CountDownLatch(1);
        embeddingState.entered.set(embeddingEntered);
        assertTrue(embeddingEntered.await(10, TimeUnit.SECONDS));
        awaitReady(KnowledgeSourceType.PURCHASE_ORDER_PRICE, order.id());
        assertEquals(SCHEMA_A, embeddingState.observedSchema.get());
        final KnowledgeDocument document = documentRepository
                .findBySourceTypeAndSourceRefIdAndDeletedFalse(
                        KnowledgeSourceType.PURCHASE_ORDER_PRICE, order.id()).orElseThrow();
        assertEquals(KnowledgeDocumentStatus.READY, document.getStatus());
        assertTrue(document.getContent().contains("Purchase order: " + order.reference()));
        assertTrue(document.getContent().contains("Product: Finalized product"));
        assertTrue(document.getContent().contains("Unit price: 9.2500 USD"));
    }

    @Test
    @DisplayName("stock report is one stable product-week chunk and changes only when source fields change")
    void stockReportSnapshotIsStableAndReflectsCurrentPosition() {
        final Product product = createProduct("Stock widget", "SKU-STOCK-1");
        final StockReportPeriod currentPeriod = StockReportPeriod.currentUtcWeek();
        final StockReportPeriod previousPeriod = StockReportPeriod.at(
                currentPeriod.weekStart().minusWeeks(1).atStartOfDay(ZoneOffset.UTC).toInstant());

        final KnowledgeSourceSnapshot previousSnapshot = sourceSnapshotService.loadStockReport(product.getId(), previousPeriod);
        assertEquals(product.getId() + ":" + previousPeriod.key(), previousSnapshot.sourceRefId());
        assertEquals(previousPeriod.weekStart(), previousSnapshot.documentDate());
        assertEquals(1, previousSnapshot.chunks().size());
        assertEquals(0, previousSnapshot.chunks().getFirst().chunkIndex());
        assertTrue(previousSnapshot.content().contains("On hand: 0"));
        assertTrue(previousSnapshot.content().contains("Reserved: 0"));
        assertTrue(previousSnapshot.content().contains("Unit: UNIT"));

        final String previousDocumentId = sourceDocumentLifecycle.findOrCreate(previousSnapshot);
        ingestionService.ingestSourceSnapshot(previousDocumentId, previousSnapshot);

        final KnowledgeSourceSnapshot initial = sourceSnapshotService.loadStockReport(product.getId(), currentPeriod);
        final String currentRef = product.getId() + ":" + currentPeriod.key();
        assertEquals(currentRef, initial.sourceRefId());
        assertTrue(initial.content().contains("Active: true"));
        final String currentDocumentId = sourceDocumentLifecycle.findOrCreate(initial);
        ingestionService.ingestSourceSnapshot(currentDocumentId, initial);
        final int initialEmbeddingCalls = embeddingState.calls.get();
        final List<StoredChunk> initialChunks = chunks(SCHEMA_A, currentDocumentId);

        final KnowledgeSourceSnapshot repeated = sourceSnapshotService.loadStockReport(product.getId(), currentPeriod);
        assertEquals(initial.fingerprint(), repeated.fingerprint());
        ingestionService.ingestSourceSnapshot(currentDocumentId, repeated);
        assertEquals(initialEmbeddingCalls, embeddingState.calls.get());
        assertEquals(initialChunks, chunks(SCHEMA_A, currentDocumentId));
        assertEquals(1, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + SCHEMA_A
                + ".knowledge_documents WHERE source_type = 'STOCK_REPORT' AND source_ref_id = ? AND deleted = false",
                Integer.class, currentRef));
        assertEquals(1, chunks(SCHEMA_A, currentDocumentId).size());

        updateStockBalance(product.getId(), 12, 2);
        KnowledgeSourceSnapshot changed = sourceSnapshotService.loadStockReport(product.getId(), currentPeriod);
        assertNotEquals(initial.fingerprint(), changed.fingerprint());
        final String initialHash = documentRepository.findByIdAndDeletedFalse(currentDocumentId)
                .orElseThrow().getContentHash();
        final KnowledgeSourceSnapshot firstChangedSnapshot = changed;
        embeddingState.fail.set(true);
        assertThrows(RuntimeException.class,
                () -> ingestionService.ingestSourceSnapshot(currentDocumentId, firstChangedSnapshot));
        embeddingState.fail.set(false);
        final KnowledgeDocument afterEmbeddingFailure = documentRepository.findByIdAndDeletedFalse(currentDocumentId)
                .orElseThrow();
        assertEquals(KnowledgeDocumentStatus.FAILED, afterEmbeddingFailure.getStatus());
        assertEquals(initialHash, afterEmbeddingFailure.getContentHash());
        assertEquals(initialChunks, chunks(SCHEMA_A, currentDocumentId));

        ingestionService.ingestSourceSnapshot(currentDocumentId, changed);
        assertTrue(chunks(SCHEMA_A, currentDocumentId).getFirst().content().contains("On hand: 12"));
        int embeddingCalls = embeddingState.calls.get();

        updateStockBalance(product.getId(), 12, 4);
        changed = sourceSnapshotService.loadStockReport(product.getId(), currentPeriod);
        ingestionService.ingestSourceSnapshot(currentDocumentId, changed);
        assertTrue(chunks(SCHEMA_A, currentDocumentId).getFirst().content().contains("Reserved: 4"));
        assertEquals(embeddingCalls + 1, embeddingState.calls.get());
        embeddingCalls = embeddingState.calls.get();

        updateProductStockMetadata(product.getId(), 8, false);
        changed = sourceSnapshotService.loadStockReport(product.getId(), currentPeriod);
        ingestionService.ingestSourceSnapshot(currentDocumentId, changed);
        final StoredChunk currentChunk = chunks(SCHEMA_A, currentDocumentId).getFirst();
        assertTrue(currentChunk.content().contains("Reorder level: 8"));
        assertTrue(currentChunk.content().contains("Active: false"));
        assertEquals("SKU-STOCK-1", currentChunk.sku());
        assertEquals(currentPeriod.weekStart(), currentChunk.documentDate());
        assertEquals(embeddingCalls + 1, embeddingState.calls.get());

        assertEquals(2, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + SCHEMA_A
                + ".knowledge_documents WHERE source_type = 'STOCK_REPORT' AND source_ref_id LIKE ? AND deleted = false",
                Integer.class, product.getId() + ":%"));
        assertEquals(1, chunks(SCHEMA_A, previousDocumentId).size());
    }

    @Test
    @DisplayName("soft-deleted products are excluded from new reports while prior weekly documents remain")
    void stockReportExcludesDeletedProductAndRetainsPreviousWeek() {
        final Product product = createProduct("Deleted stock item", "SKU-STOCK-DELETED");
        final StockReportPeriod previousPeriod = StockReportPeriod.at(
                StockReportPeriod.currentUtcWeek().weekStart().minusWeeks(1)
                        .atStartOfDay(ZoneOffset.UTC).toInstant());
        final KnowledgeSourceSnapshot previous = sourceSnapshotService.loadStockReport(product.getId(), previousPeriod);
        final String previousDocumentId = sourceDocumentLifecycle.findOrCreate(previous);
        ingestionService.ingestSourceSnapshot(previousDocumentId, previous);

        transactions.execute(status -> {
            final Product locked = productRepository.findByIdAndDeletedFalseForUpdate(product.getId()).orElseThrow();
            productRepository.delete(locked);
            return null;
        });

        assertThrows(ResourceNotFoundException.class,
                () -> sourceSnapshotService.loadStockReport(product.getId(), StockReportPeriod.currentUtcWeek()));
        assertTrue(documentRepository.findByIdAndDeletedFalse(previousDocumentId).isPresent());
        assertEquals(1, chunks(SCHEMA_A, previousDocumentId).size());
        assertEquals(0, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + SCHEMA_A
                + ".knowledge_documents WHERE source_type = 'STOCK_REPORT' AND source_ref_id = ? AND deleted = false",
                Integer.class, product.getId() + ":" + StockReportPeriod.currentUtcWeek().key()));
    }

    @Test
    @DisplayName("stock report documents and chunks remain isolated across tenant schemas")
    void stockReportPersistenceIsTenantIsolated() {
        final Product productA = createProductWithId(SCHEMA_A,
                "shared-stock-product", "Tenant A stock", "SKU-A-STOCK");
        final StockReportPeriod period = StockReportPeriod.currentUtcWeek();
        final KnowledgeSourceSnapshot snapshotA = sourceSnapshotService.loadStockReport(productA.getId(), period);
        final String documentA = sourceDocumentLifecycle.findOrCreate(snapshotA);
        ingestionService.ingestSourceSnapshot(documentA, snapshotA);

        useTenantB();
        final Product productB = createProductWithId(SCHEMA_B,
                "shared-stock-product", "Tenant B stock", "SKU-B-STOCK");
        final KnowledgeSourceSnapshot snapshotB = sourceSnapshotService.loadStockReport(productB.getId(), period);
        final String documentB = sourceDocumentLifecycle.findOrCreate(snapshotB);
        ingestionService.ingestSourceSnapshot(documentB, snapshotB);

        assertNotEquals(documentA, documentB);
        assertTrue(chunks(SCHEMA_A, documentA).getFirst().content().contains("Tenant A stock"));
        assertTrue(chunks(SCHEMA_B, documentB).getFirst().content().contains("Tenant B stock"));
        assertEquals(0, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + SCHEMA_A
                + ".knowledge_chunks WHERE document_id = ? AND content LIKE '%Tenant B stock%'", Integer.class, documentA));
        useTenantA();
        assertTrue(documentRepository.findByIdAndDeletedFalse(documentA).orElseThrow()
                .getContent().contains("Tenant A stock"));
    }

    @Test
    @DisplayName("stock events run after commit under the resolved tenant and rolled back events are ignored")
    void stockEventAfterCommitAndRollbackIsolation() throws Exception {
        final Product product = createProduct("Event stock item", "SKU-STOCK-EVENT");
        final StockReportPeriod period = StockReportPeriod.currentUtcWeek();
        final String sourceRef = period.sourceReference(product.getId());

        assertThrows(IllegalStateException.class, () -> transactions.execute(status -> {
            eventPublisher.publishEvent(new KnowledgeStockReportChangedEvent(TENANT_A, product.getId()));
            throw new IllegalStateException("rollback stock event");
        }));
        assertTrue(documentRepository.findBySourceTypeAndSourceRefIdAndDeletedFalse(
                KnowledgeSourceType.STOCK_REPORT, sourceRef).isEmpty());
        assertEquals(0, embeddingState.calls.get());

        embeddingState.entered.set(new CountDownLatch(1));
        transactions.execute(status -> {
            eventPublisher.publishEvent(new KnowledgeStockReportChangedEvent(TENANT_A, product.getId()));
            return null;
        });
        final CountDownLatch entered = embeddingState.entered.get();
        assertTrue(entered.await(10, TimeUnit.SECONDS));
        awaitStockReportContent(sourceRef, "Event stock item");
        assertEquals(SCHEMA_A, embeddingState.observedSchema.get());

        final java.util.concurrent.CompletableFuture<String> contextAfterTask = new java.util.concurrent.CompletableFuture<>();
        knowledgeIngestionExecutor.execute(() -> contextAfterTask.complete(
                String.valueOf(TenantContext.getCurrentTenant()) + "/" + TenantContext.getCurrentSchema()));
        assertEquals("null/null", contextAfterTask.get(10, TimeUnit.SECONDS));
        embeddingState.entered.set(null);
    }

    @Test
    @DisplayName("daily reconciliation repairs missed events, isolates failures, and restores tenant context")
    void dailyStockReconciliationRepairsMissedEventsAndIsolatesFailures() {
        insertTenant(TENANT_C, "rag_schema_missing", "rag-test-c@example.com");
        cacheManager.getCache("tenantSchemas").clear();
        final Product missedEventProduct = createProduct("Missed event item", "SKU-MISSED");

        TenantContext.clearCurrentTenant();
        stockReportScheduler.reconcileDaily();
        assertNull(TenantContext.getCurrentTenant());
        assertNull(TenantContext.getCurrentSchema());
        useTenantA();
        final String missedRef = StockReportPeriod.currentUtcWeek().sourceReference(missedEventProduct.getId());
        final KnowledgeDocument recovered = documentRepository
                .findBySourceTypeAndSourceRefIdAndDeletedFalse(KnowledgeSourceType.STOCK_REPORT, missedRef)
                .orElseThrow();
        assertEquals(KnowledgeDocumentStatus.READY, recovered.getStatus());
        assertTrue(recovered.getContent().contains("On hand: 0"));
        TenantContext.clearCurrentTenant();
        assertNull(TenantContext.getCurrentTenant());
        assertNull(TenantContext.getCurrentSchema());

        useTenantA();
        final Product failureA = createProduct("Failure stock A", "SKU-FAIL-A");
        final Product failureB = createProduct("Failure stock B", "SKU-FAIL-B");
        final Product failureC = createProduct("Failure stock C", "SKU-FAIL-C");
        TenantContext.clearCurrentTenant();
        embeddingState.fail.set(true);
        stockReportScheduler.reconcileDaily();
        embeddingState.fail.set(false);

        assertNull(TenantContext.getCurrentTenant());
        assertNull(TenantContext.getCurrentSchema());
        useTenantA();
        for (final Product failedProduct : List.of(failureA, failureB, failureC)) {
            final String ref = StockReportPeriod.currentUtcWeek().sourceReference(failedProduct.getId());
            assertEquals(KnowledgeDocumentStatus.FAILED,
                    documentRepository.findBySourceTypeAndSourceRefIdAndDeletedFalse(
                            KnowledgeSourceType.STOCK_REPORT, ref).orElseThrow().getStatus());
        }
        TenantContext.clearCurrentTenant();
        assertNull(TenantContext.getCurrentTenant());
        assertNull(TenantContext.getCurrentSchema());
        useTenantA();
    }

    @Test
    @DisplayName("source mutation during embedding rejects stale stock payload and preserves prior chunks and hash")
    void stockMutationDuringEmbeddingRejectsStalePayload() throws Exception {
        final Product product = createProduct("Racing stock item", "SKU-RACE-STOCK");
        updateStockBalance(product.getId(), 1, 0);
        final StockReportPeriod period = StockReportPeriod.currentUtcWeek();
        final KnowledgeSourceSnapshot initial = sourceSnapshotService.loadStockReport(product.getId(), period);
        final String documentId = sourceDocumentLifecycle.findOrCreate(initial);
        ingestionService.ingestSourceSnapshot(documentId, initial);
        final List<StoredChunk> previousChunks = chunks(SCHEMA_A, documentId);
        final String previousHash = documentRepository.findByIdAndDeletedFalse(documentId).orElseThrow().getContentHash();

        updateStockBalance(product.getId(), 2, 0);
        final KnowledgeSourceSnapshot stale = sourceSnapshotService.loadStockReport(product.getId(), period);
        final CountDownLatch embeddingEntered = new CountDownLatch(1);
        final CountDownLatch releaseEmbedding = new CountDownLatch(1);
        embeddingState.entered.set(embeddingEntered);
        embeddingState.release.set(releaseEmbedding);
        final ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            final Future<?> ingestion = worker.submit(() -> {
                useTenantA();
                try {
                    ingestionService.ingestSourceSnapshot(documentId, stale);
                } finally {
                    TenantContext.clearCurrentTenant();
                }
            });
            assertTrue(embeddingEntered.await(10, TimeUnit.SECONDS));
            updateStockBalance(product.getId(), 3, 0);
            releaseEmbedding.countDown();
            final java.util.concurrent.ExecutionException failure = assertThrows(
                    java.util.concurrent.ExecutionException.class, () -> ingestion.get(10, TimeUnit.SECONDS));
            assertInstanceOf(SourceSnapshotSupersededException.class, failure.getCause());
        } finally {
            releaseEmbedding.countDown();
            worker.shutdownNow();
            embeddingState.entered.set(null);
            embeddingState.release.set(null);
        }

        final KnowledgeDocument afterStale = documentRepository.findByIdAndDeletedFalse(documentId).orElseThrow();
        assertEquals(KnowledgeDocumentStatus.READY, afterStale.getStatus());
        assertEquals(previousHash, afterStale.getContentHash());
        assertEquals(previousChunks, chunks(SCHEMA_A, documentId));

        final KnowledgeSourceSnapshot latest = sourceSnapshotService.loadStockReport(product.getId(), period);
        ingestionService.ingestSourceSnapshot(documentId, latest);
        assertTrue(chunks(SCHEMA_A, documentId).getFirst().content().contains("On hand: 3"));
    }

    @Test
    @DisplayName("initial balance creation waits for the Product lock held by a stock snapshot")
    void initialBalanceCreationSerializesWithStockSnapshot() throws Exception {
        final Product product = createProduct("Initial stock", "SKU-INITIAL-STOCK");
        final StockReportPeriod period = StockReportPeriod.currentUtcWeek();
        final KnowledgeSourceSnapshot initial = sourceSnapshotService.loadStockReport(product.getId(), period);
        assertTrue(initial.content().contains("On hand: 0"));
        final String documentId = sourceDocumentLifecycle.findOrCreate(initial);
        ingestionService.ingestSourceSnapshot(documentId, initial);
        assertTrue(stockBalanceRepository.findById(product.getId()).isEmpty());

        final CountDownLatch snapshotLockHeld = new CountDownLatch(1);
        final CountDownLatch releaseSnapshotLock = new CountDownLatch(1);
        final CountDownLatch writerStarted = new CountDownLatch(1);
        final ExecutorService workers = Executors.newFixedThreadPool(2);
        try {
            final Future<?> snapshotLock = workers.submit(() -> {
                useTenantA();
                try {
                    transactions.execute(status -> {
                        productRepository.findByIdAndDeletedFalseForUpdate(product.getId()).orElseThrow();
                        assertTrue(stockBalanceRepository.findByProductIdForUpdate(product.getId()).isEmpty());
                        snapshotLockHeld.countDown();
                        try {
                            if (!releaseSnapshotLock.await(10, TimeUnit.SECONDS)) {
                                throw new IllegalStateException("snapshot lock release timed out");
                            }
                        } catch (final InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                            throw new IllegalStateException("snapshot lock wait interrupted", interrupted);
                        }
                        return null;
                    });
                } finally {
                    TenantContext.clearCurrentTenant();
                }
            });
            assertTrue(snapshotLockHeld.await(10, TimeUnit.SECONDS));

            final Future<?> writer = workers.submit(() -> {
                useTenantA();
                writerStarted.countDown();
                try {
                    stockLedgerService.postMovement(StockMovementRequest.builder()
                            .productId(product.getId()).type(TypeMvt.IN).quantity(4)
                            .reason(MovementReason.OPENING_BALANCE).build());
                } finally {
                    TenantContext.clearCurrentTenant();
                }
            });
            assertTrue(writerStarted.await(10, TimeUnit.SECONDS));
            assertThrows(TimeoutException.class, () -> writer.get(200, TimeUnit.MILLISECONDS));
            releaseSnapshotLock.countDown();
            snapshotLock.get(10, TimeUnit.SECONDS);
            writer.get(10, TimeUnit.SECONDS);
        } finally {
            releaseSnapshotLock.countDown();
            workers.shutdownNow();
        }

        assertEquals(4, stockBalanceRepository.findById(product.getId()).orElseThrow().getOnHand());
        awaitStockReportContent(period.sourceReference(product.getId()), "On hand: 4");
    }

    @Test
    @DisplayName("overlapping daily reconciliation runs in one instance are single-flight")
    void overlappingStockReconciliationRunsAreSingleFlight() throws Exception {
        final Product product = createProduct("Overlapping scan item", "SKU-OVERLAP");
        final CountDownLatch embeddingEntered = new CountDownLatch(1);
        final CountDownLatch releaseEmbedding = new CountDownLatch(1);
        embeddingState.entered.set(embeddingEntered);
        embeddingState.release.set(releaseEmbedding);
        final ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            final Future<?> firstRun = worker.submit(() -> stockReportScheduler.reconcileDaily());
            assertTrue(embeddingEntered.await(10, TimeUnit.SECONDS));
            stockReportScheduler.reconcileDaily();
            releaseEmbedding.countDown();
            firstRun.get(15, TimeUnit.SECONDS);
        } finally {
            releaseEmbedding.countDown();
            worker.shutdownNow();
            embeddingState.entered.set(null);
            embeddingState.release.set(null);
        }
        assertEquals(1, embeddingState.calls.get());
        final String sourceRef = StockReportPeriod.currentUtcWeek().sourceReference(product.getId());
        assertEquals(KnowledgeDocumentStatus.READY,
                documentRepository.findBySourceTypeAndSourceRefIdAndDeletedFalse(
                        KnowledgeSourceType.STOCK_REPORT, sourceRef).orElseThrow().getStatus());
    }

    @Test
    @DisplayName("daily reconciliation soft-deletes orphaned current-week stock reports and preserves prior weeks")
    void dailyReconciliationSoftDeletesOrphanedCurrentWeekStockReport() {
        final Product product = createProduct("Orphaned stock item", "SKU-ORPHAN-STOCK");
        final StockReportPeriod currentPeriod = StockReportPeriod.currentUtcWeek();
        final StockReportPeriod previousPeriod = StockReportPeriod.at(
                currentPeriod.weekStart().minusWeeks(1).atStartOfDay(ZoneOffset.UTC).toInstant());

        final KnowledgeSourceSnapshot previous = sourceSnapshotService.loadStockReport(product.getId(), previousPeriod);
        final String previousDocumentId = sourceDocumentLifecycle.findOrCreate(previous);
        ingestionService.ingestSourceSnapshot(previousDocumentId, previous);

        final KnowledgeSourceSnapshot current = sourceSnapshotService.loadStockReport(product.getId(), currentPeriod);
        final String currentDocumentId = sourceDocumentLifecycle.findOrCreate(current);
        ingestionService.ingestSourceSnapshot(currentDocumentId, current);

        // Soft-delete without publishing KnowledgeProductChangedEvent to simulate a lost in-memory event.
        transactions.execute(status -> {
            final Product locked = productRepository.findByIdAndDeletedFalseForUpdate(product.getId()).orElseThrow();
            productRepository.delete(locked);
            return null;
        });

        TenantContext.clearCurrentTenant();
        stockReportScheduler.reconcileDaily();
        assertNull(TenantContext.getCurrentTenant());
        assertNull(TenantContext.getCurrentSchema());

        useTenantA();
        assertTrue(isDeleted(SCHEMA_A, currentDocumentId));
        assertTrue(documentRepository.findByIdAndDeletedFalse(currentDocumentId).isEmpty());
        assertFalse(isDeleted(SCHEMA_A, previousDocumentId));
        assertTrue(documentRepository.findByIdAndDeletedFalse(previousDocumentId).isPresent());
        assertEquals(1, chunks(SCHEMA_A, previousDocumentId).size());
        final List<VectorSearchResult> searchHits = vectorStoreRepository.search(
                axisVector("Orphaned stock item".hashCode() & 1),
                new VectorSearchFilter(KnowledgeSourceType.STOCK_REPORT, null, "SKU-ORPHAN-STOCK",
                        currentPeriod.weekStart(), currentPeriod.weekStart(), 5));
        assertTrue(searchHits.isEmpty());
    }

    private KnowledgeDocument createDocument(final KnowledgeSourceType sourceType, final String sourceRef) {
        final KnowledgeDocument document = KnowledgeDocument.builder()
                .sourceType(sourceType)
                .sourceRefId(sourceRef)
                .title("Contract " + sourceRef)
                .metadata(objectMapper.createObjectNode())
                .status(KnowledgeDocumentStatus.PROCESSING)
                .build();
        return documentRepository.saveAndFlush(document);
    }

    private KnowledgeDocument createCatalogDocument(
            final String sourceRef, final String vendorId, final String sku) {
        final KnowledgeDocument document = KnowledgeDocument.builder()
                .sourceType(KnowledgeSourceType.VENDOR_CATALOG)
                .sourceRefId(sourceRef)
                .vendorId(vendorId)
                .title("Catalog " + sourceRef)
                .status(KnowledgeDocumentStatus.PROCESSING)
                .metadata(objectMapper.valueToTree(Map.of("chunkMetadata", List.of(
                        Map.of("sku", sku, "documentDate", "2026-01-01"),
                        Map.of("sku", sku, "documentDate", "2026-01-01")))))
                .build();
        return documentRepository.saveAndFlush(document);
    }

    private void replace(
            final String documentId,
            final KnowledgeSourceType sourceType,
            final List<VectorChunkWrite> writes) {
        transactions.execute(status -> {
            vectorStoreRepository.replaceActiveDocumentChunks(documentId, sourceType, writes);
            return null;
        });
    }

    private KnowledgeDocument loadDetached(final String id) {
        return transactions.execute(status -> documentRepository.findByIdAndDeletedFalse(id).orElseThrow());
    }

    private List<StoredChunk> chunks(final String schema, final String documentId) {
        return jdbcTemplate.query("SELECT id, chunk_index, content, vendor_id, sku, doc_date "
                        + "FROM " + schema + ".knowledge_chunks WHERE document_id = ? ORDER BY chunk_index",
                (rs, row) -> new StoredChunk(rs.getString("id"), rs.getInt("chunk_index"),
                        rs.getString("content"), rs.getString("vendor_id"), rs.getString("sku"),
                        rs.getDate("doc_date") == null ? null : rs.getDate("doc_date").toLocalDate()), documentId);
    }

    private List<String> migrationVersions(final String schema) {
        return jdbcTemplate.queryForList("SELECT version FROM " + schema
                + ".flyway_schema_history WHERE success = true ORDER BY installed_rank", String.class);
    }

    private long versionInDatabase(final String schema, final String id) {
        return jdbcTemplate.queryForObject("SELECT version FROM " + schema
                + ".knowledge_documents WHERE id = ?", Long.class, id);
    }

    private String titleInDatabase(final String schema, final String id) {
        return jdbcTemplate.queryForObject("SELECT title FROM " + schema
                + ".knowledge_documents WHERE id = ?", String.class, id);
    }

    private boolean isDeleted(final String schema, final String id) {
        return Boolean.TRUE.equals(jdbcTemplate.queryForObject("SELECT deleted FROM " + schema
                + ".knowledge_documents WHERE id = ?", Boolean.class, id));
    }

    private void createFailSecondChunkTrigger(final String schema) {
        jdbcTemplate.execute("CREATE FUNCTION " + schema + ".reject_second_knowledge_chunk() RETURNS trigger "
                + "LANGUAGE plpgsql AS $$ BEGIN IF NEW.chunk_index = 1 THEN "
                + "RAISE EXCEPTION 'forced test insertion failure'; END IF; RETURN NEW; END; $$");
        jdbcTemplate.execute("CREATE TRIGGER reject_second_knowledge_chunk BEFORE INSERT ON " + schema
                + ".knowledge_chunks FOR EACH ROW EXECUTE FUNCTION " + schema + ".reject_second_knowledge_chunk()");
    }

    private void insertTenant(final String id, final String companyCode, final String email) {
        jdbcTemplate.update("INSERT INTO public.tenants (id, deleted, created_at, admin_email, admin_full_name, "
                        + "admin_password, admin_username, company_code, company_name, email, status) "
                        + "VALUES (?, false, now(), ?, 'RAG Test', 'test-only', ?, ?, 'RAG Test', ?, 'ACTIVE')",
                id, "admin-" + email, "user-" + companyCode, companyCode, email);
    }

    private void dropSchemasAndTenants() {
        jdbcTemplate.execute("DROP SCHEMA IF EXISTS " + SCHEMA_A + " CASCADE");
        jdbcTemplate.execute("DROP SCHEMA IF EXISTS " + SCHEMA_B + " CASCADE");
        jdbcTemplate.update("DELETE FROM public.tenants WHERE id IN (?, ?, ?)", TENANT_A, TENANT_B, TENANT_C);
    }

    private void useTenantA() {
        TenantContext.setCurrentTenant(TENANT_A);
        TenantContext.setCurrentSchema(SCHEMA_A);
    }

    private void useTenantB() {
        TenantContext.setCurrentTenant(TENANT_B);
        TenantContext.setCurrentSchema(SCHEMA_B);
    }

    private Product createProduct(final String name, final String sku) {
        return productRepository.saveAndFlush(Product.builder()
                .name(name).reference(sku).description("test description").price(new BigDecimal("10.00"))
                .unitOfMeasure("UNIT").alertThreshold(1).active(true).build());
    }

    private Product createProductWithId(final String schema, final String id, final String name, final String sku) {
        if (!SCHEMA_A.equals(schema) && !SCHEMA_B.equals(schema)) {
            throw new IllegalArgumentException("Unexpected test schema");
        }
        jdbcTemplate.update("INSERT INTO " + schema + ".products "
                        + "(id, created_at, created_by, deleted, alert_threshold, description, name, price, "
                        + "reference, unit_of_measure, active) "
                        + "VALUES (?, now(), 'test', false, 1, 'test description', ?, 10.00, ?, 'UNIT', true)",
                id, name, sku);
        return Product.builder().id(id).name(name).reference(sku).description("test description")
                .price(new BigDecimal("10.00")).unitOfMeasure("UNIT").alertThreshold(1).active(true).build();
    }

    private void updateStockBalance(final String productId, final int onHand, final int reserved) {
        transactions.execute(status -> {
            productRepository.findByIdAndDeletedFalseForUpdate(productId).orElseThrow();
            final StockBalance balance = stockBalanceRepository.findByProductIdForUpdate(productId)
                    .orElseGet(() -> StockBalance.builder().productId(productId).onHand(0).reserved(0).build());
            balance.setOnHand(onHand);
            balance.setReserved(reserved);
            stockBalanceRepository.saveAndFlush(balance);
            return null;
        });
    }

    private void updateProductStockMetadata(final String productId, final int alertThreshold, final boolean active) {
        transactions.execute(status -> {
            final Product product = productRepository.findByIdAndDeletedFalseForUpdate(productId).orElseThrow();
            product.setAlertThreshold(alertThreshold);
            product.setActive(active);
            productRepository.saveAndFlush(product);
            return null;
        });
    }

    private KnowledgeDocument awaitStockReportContent(final String sourceRef, final String text)
            throws InterruptedException {
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            final KnowledgeDocument document = documentRepository
                    .findBySourceTypeAndSourceRefIdAndDeletedFalse(KnowledgeSourceType.STOCK_REPORT, sourceRef)
                    .orElse(null);
            if (document != null && document.getStatus() == KnowledgeDocumentStatus.READY
                    && document.getContent() != null && document.getContent().contains(text)) {
                return document;
            }
            Thread.sleep(20);
        }
        fail("Stock report did not become READY with expected content for source " + sourceRef);
        return null;
    }

    private PurchaseOrderResponseFixture createAndFinalizeOrder(final Vendor vendor, final Product product) {
        final PurchaseOrderResponse created = purchaseOrderService.create(PurchaseOrderRequest.builder()
                .vendorId(vendor.getId())
                .currency("USD")
                .lines(List.of(PurchaseOrderLineRequest.builder()
                        .productId(product.getId()).quantity(2).unitPrice(new BigDecimal("9.2500")).build()))
                .build());
        purchaseOrderService.approve(created.getId(), null);
        final PurchaseOrderResponse finalized = purchaseOrderService.finalize(created.getId());
        assertEquals(PurchaseOrderStatus.FINALIZED, finalized.getStatus());
        return new PurchaseOrderResponseFixture(finalized.getId(), finalized.getReference());
    }

    private KnowledgeDocument awaitReady(final KnowledgeSourceType sourceType, final String sourceRefId)
            throws InterruptedException {
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            final KnowledgeDocument document = documentRepository
                    .findBySourceTypeAndSourceRefIdAndDeletedFalse(sourceType, sourceRefId).orElse(null);
            if (document != null && document.getStatus() == KnowledgeDocumentStatus.READY) {
                return document;
            }
            Thread.sleep(20);
        }
        fail("Knowledge document did not become READY for source " + sourceType + "/" + sourceRefId);
        return null;
    }

    private VectorChunkWrite write(
            final String documentId, final int index, final String content, final float[] embedding) {
        return new VectorChunkWrite(documentId, index, content, 4,
                documentRepository.findByIdAndDeletedFalse(documentId).orElseThrow().getSourceType(), embedding);
    }

    private VectorChunkWrite writeAs(
            final String documentId,
            final int index,
            final String content,
            final KnowledgeSourceType expectedSourceType,
            final float[] embedding) {
        return new VectorChunkWrite(documentId, index, content, 4, expectedSourceType, embedding);
    }

    private static float[] axisVector(final int axis) {
        final float[] vector = new float[768];
        vector[axis] = 1.0f;
        return vector;
    }

    private static float[] vectorFor(final int axis) {
        return axisVector(axis);
    }

    private record StoredChunk(
            String id, int index, String content, String vendorId, String sku, java.time.LocalDate documentDate) {
    }

    private record PurchaseOrderResponseFixture(String id, String reference) {
    }

    static final class EmbeddingState {
        final AtomicInteger calls = new AtomicInteger();
        final AtomicBoolean fail = new AtomicBoolean();
        final AtomicReference<String> observedSchema = new AtomicReference<>();
        final AtomicReference<CountDownLatch> entered = new AtomicReference<>();
        final AtomicReference<CountDownLatch> release = new AtomicReference<>();

        void reset() {
            calls.set(0);
            fail.set(false);
            observedSchema.set(null);
            entered.set(null);
            release.set(null);
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class EmbeddingTestConfiguration {
        @Bean
        EmbeddingState embeddingState() {
            return new EmbeddingState();
        }

        @Bean
        @Primary
        EmbeddingModel testEmbeddingModel() {
            return mock(EmbeddingModel.class);
        }
    }
}
