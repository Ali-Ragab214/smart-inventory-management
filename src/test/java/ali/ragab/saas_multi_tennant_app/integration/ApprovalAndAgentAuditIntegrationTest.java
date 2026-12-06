package ali.ragab.saas_multi_tennant_app.integration;

import ali.ragab.saas_multi_tennant_app.agents.common.AgentRunContext;
import ali.ragab.saas_multi_tennant_app.agents.common.AgentRunStatus;
import ali.ragab.saas_multi_tennant_app.agents.common.AgentType;
import ali.ragab.saas_multi_tennant_app.agents.common.ApprovalHandler;
import ali.ragab.saas_multi_tennant_app.agents.common.ApprovalStatus;
import ali.ragab.saas_multi_tennant_app.agents.po.PurchaseOrderAgentService;
import ali.ragab.saas_multi_tennant_app.config.TenantContext;
import ali.ragab.saas_multi_tennant_app.entities.ApprovalRequest;
import ali.ragab.saas_multi_tennant_app.entities.Product;
import ali.ragab.saas_multi_tennant_app.entities.PurchaseOrder;
import ali.ragab.saas_multi_tennant_app.entities.PurchaseOrderSource;
import ali.ragab.saas_multi_tennant_app.entities.PurchaseOrderStatus;
import ali.ragab.saas_multi_tennant_app.entities.Vendor;
import ali.ragab.saas_multi_tennant_app.entities.VendorProduct;
import ali.ragab.saas_multi_tennant_app.exceptions.InvalidRequestException;
import ali.ragab.saas_multi_tennant_app.repositories.ApprovalRequestRepository;
import ali.ragab.saas_multi_tennant_app.repositories.ProductRepository;
import ali.ragab.saas_multi_tennant_app.repositories.PurchaseOrderRepository;
import ali.ragab.saas_multi_tennant_app.repositories.VendorProductRepository;
import ali.ragab.saas_multi_tennant_app.repositories.VendorRepository;
import ali.ragab.saas_multi_tennant_app.requests.ApprovalDecisionRequest;
import ali.ragab.saas_multi_tennant_app.requests.PurchaseOrderLineRequest;
import ali.ragab.saas_multi_tennant_app.requests.PurchaseOrderRequest;
import ali.ragab.saas_multi_tennant_app.responses.AgentRunLogResponse;
import ali.ragab.saas_multi_tennant_app.responses.AgentRunResponse;
import ali.ragab.saas_multi_tennant_app.responses.ApprovalResponse;
import ali.ragab.saas_multi_tennant_app.responses.PurchaseOrderActionResponse;
import ali.ragab.saas_multi_tennant_app.responses.PurchaseOrderResponse;
import ali.ragab.saas_multi_tennant_app.services.AgentRunService;
import ali.ragab.saas_multi_tennant_app.services.ApprovalService;
import ali.ragab.saas_multi_tennant_app.services.PurchaseOrderService;
import ali.ragab.saas_multi_tennant_app.services.TenantMigrationService;
import jakarta.persistence.EntityNotFoundException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "app.platform-admin.username=platform-admin",
        "app.platform-admin.email=platform-admin@example.com",
        "app.platform-admin.password=platform-admin",
        "app.tenant-migrations.migrate-on-startup=false"
})
@Import(ApprovalAndAgentAuditIntegrationTest.StubHandlerConfig.class)
@Testcontainers(disabledWithoutDocker = true)
class ApprovalAndAgentAuditIntegrationTest {

    private static final String SCHEMA_A = "tenant_appr_a";
    private static final String SCHEMA_B = "tenant_appr_b";

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("pgvector/pgvector:pg17");

    @Autowired private TenantMigrationService tenantMigrationService;
    @Autowired private AgentRunService agentRunService;
    @Autowired private ApprovalService approvalService;
    @Autowired private ApprovalRequestRepository approvalRequestRepository;
    @Autowired private PurchaseOrderAgentService purchaseOrderAgentService;
    @Autowired private PurchaseOrderService purchaseOrderService;
    @Autowired private PurchaseOrderRepository purchaseOrderRepository;
    @Autowired private VendorRepository vendorRepository;
    @Autowired private ProductRepository productRepository;
    @Autowired private VendorProductRepository vendorProductRepository;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private StubReorderHandler stubReorderHandler;

    private String vendorAId;
    private String productAId;

    @DynamicPropertySource
    static void databaseProperties(final DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @BeforeEach
    void setUp() {
        stubReorderHandler.reset();
        dropSchemas();
        jdbcTemplate.execute("CREATE SCHEMA " + SCHEMA_A);
        jdbcTemplate.execute("CREATE SCHEMA " + SCHEMA_B);
        tenantMigrationService.migrateSchema(SCHEMA_A);
        tenantMigrationService.migrateSchema(SCHEMA_B);

        useSchema(SCHEMA_A);
        final Vendor vendorA = vendorRepository.save(Vendor.builder()
                .name("Vendor A").code("V-A").currency("USD").active(true).build());
        final Product productA = productRepository.save(Product.builder()
                .name("Widget A").reference("SKU-A").alertThreshold(5)
                .price(new BigDecimal("10.00")).unitOfMeasure("UNIT").active(true).build());
        vendorProductRepository.save(VendorProduct.builder()
                .vendor(vendorA).product(productA).unitPrice(new BigDecimal("8.5000"))
                .currency("USD").minOrderQty(1).active(true).build());
        vendorAId = vendorA.getId();
        productAId = productA.getId();
    }

    @AfterEach
    void tearDown() {
        TenantContext.clearCurrentTenant();
    }

    private void dropSchemas() {
        jdbcTemplate.execute("DROP SCHEMA IF EXISTS " + SCHEMA_A + " CASCADE");
        jdbcTemplate.execute("DROP SCHEMA IF EXISTS " + SCHEMA_B + " CASCADE");
    }

    private void useSchema(final String schema) {
        TenantContext.setCurrentTenant(schema);
        TenantContext.setCurrentSchema(schema);
    }

    @Test
    @DisplayName("PO Agent proposal creates no PO before approval; approve creates AGENT PO and logs steps")
    void poProposalApproveCreatesPoAndLogsSteps() {
        useSchema(SCHEMA_A);

        final PurchaseOrderRequest proposal = PurchaseOrderRequest.builder()
                .vendorId(vendorAId)
                .reasoning("SKU-A below threshold")
                .lines(List.of(PurchaseOrderLineRequest.builder()
                        .productId(productAId).quantity(10).build()))
                .build();

        final ApprovalResponse pending = purchaseOrderAgentService.proposePurchaseOrder(proposal, "LOW_STOCK_CHECK");
        assertEquals(ApprovalStatus.PENDING, pending.getStatus());
        assertEquals("SKU-A below threshold", pending.getReasoning());
        assertNull(pending.getTargetId());

        // Critical HITL check: NO PurchaseOrder exists before manager approval
        assertEquals(0, purchaseOrderRepository.count());

        final AgentRunResponse runBefore = agentRunService.findById(pending.getRunId());
        assertEquals(AgentRunStatus.WAITING_APPROVAL, runBefore.getStatus());
        assertEquals(2, runBefore.getLogs().size());

        // Manager approves
        approvalService.approve(pending.getId(), ApprovalDecisionRequest.builder().note("Looks good").build());
        final ApprovalResponse afterApprove = approvalService.findById(pending.getId());

        assertEquals(ApprovalStatus.APPROVED, afterApprove.getStatus());
        assertTrue(afterApprove.getProcessed());
        assertNull(afterApprove.getProcessingError());
        assertNotNull(afterApprove.getTargetId());

        // PO now exists and is APPROVED with source=AGENT and approvalId linked
        final PurchaseOrder createdPo = purchaseOrderRepository.findByIdAndDeletedFalse(afterApprove.getTargetId())
                .orElseThrow();
        assertEquals(PurchaseOrderSource.AGENT, createdPo.getSource());
        assertEquals(PurchaseOrderStatus.APPROVED, createdPo.getStatus());
        assertEquals(pending.getId(), createdPo.getApprovalId());
        assertEquals(10, createdPo.getLines().get(0).getQuantity());
        assertEquals(new BigDecimal("85.00"), createdPo.getTotal());

        // Run completed and all 4 steps logged sequentially
        final AgentRunResponse runAfter = agentRunService.findById(pending.getRunId());
        assertEquals(AgentRunStatus.COMPLETED, runAfter.getStatus());
        assertEquals(4, runAfter.getLogs().size());
        assertEquals("VALIDATE_PROPOSAL", runAfter.getLogs().get(0).getStepName());
        assertEquals("CREATE_APPROVAL_REQUEST", runAfter.getLogs().get(1).getStepName());
        assertEquals("APPROVAL_GRANTED", runAfter.getLogs().get(2).getStepName());
        assertEquals("HANDLER_EXECUTED", runAfter.getLogs().get(3).getStepName());
    }

    @Test
    @DisplayName("Manager edit & approve applies reviewedPayload to created PurchaseOrder")
    void editAndApproveAppliesReviewedPayload() {
        useSchema(SCHEMA_A);

        final PurchaseOrderRequest proposal = PurchaseOrderRequest.builder()
                .vendorId(vendorAId)
                .reasoning("Restock SKU-A")
                .lines(List.of(PurchaseOrderLineRequest.builder()
                        .productId(productAId).quantity(10).unitPrice(new BigDecimal("8.5000")).build()))
                .build();

        final ApprovalResponse pending = purchaseOrderAgentService.proposePurchaseOrder(proposal, "REORDER");

        final JsonNode edited = objectMapper.valueToTree(PurchaseOrderRequest.builder()
                .vendorId(vendorAId)
                .notes("Manager increased quantity")
                .lines(List.of(PurchaseOrderLineRequest.builder()
                        .productId(productAId).quantity(25).unitPrice(new BigDecimal("8.0000")).build()))
                .build());

        approvalService.approve(pending.getId(),
                ApprovalDecisionRequest.builder().editedPayload(edited).note("Negotiated 8.00").build());

        final ApprovalResponse resolved = approvalService.findById(pending.getId());
        assertTrue(resolved.getProcessed());
        assertNotNull(resolved.getReviewedPayload());

        final PurchaseOrder createdPo = purchaseOrderRepository.findByIdAndDeletedFalse(resolved.getTargetId())
                .orElseThrow();
        assertEquals(25, createdPo.getLines().get(0).getQuantity());
        assertEquals(0, new BigDecimal("8.0000").compareTo(createdPo.getLines().get(0).getUnitPrice()));
        assertEquals(0, new BigDecimal("200.00").compareTo(createdPo.getTotal()));
        assertEquals("Manager increased quantity", createdPo.getNotes());
    }

    @Test
    @DisplayName("Reject prevents PO creation and double approve/reject throws IllegalStateException")
    void rejectPreventsPoAndDoubleDecisionFails() {
        useSchema(SCHEMA_A);

        final PurchaseOrderRequest proposal = PurchaseOrderRequest.builder()
                .vendorId(vendorAId)
                .reasoning("Optional restock")
                .lines(List.of(PurchaseOrderLineRequest.builder()
                        .productId(productAId).quantity(5).build()))
                .build();

        final ApprovalResponse pending = purchaseOrderAgentService.proposePurchaseOrder(proposal, "MANUAL");
        approvalService.reject(pending.getId(), ApprovalDecisionRequest.builder().note("Not needed").build());

        final ApprovalResponse rejected = approvalService.findById(pending.getId());
        assertEquals(ApprovalStatus.REJECTED, rejected.getStatus());
        assertTrue(rejected.getProcessed());
        assertEquals(0, purchaseOrderRepository.count());

        assertThrows(IllegalStateException.class,
                () -> approvalService.reject(pending.getId(),
                        ApprovalDecisionRequest.builder().note("Again").build()));
        assertThrows(IllegalStateException.class,
                () -> approvalService.approve(pending.getId(), new ApprovalDecisionRequest()));
    }

    @Test
    @DisplayName("Handler executes only AFTER commit and exactly once")
    void handlerExecutesOnlyAfterCommit() {
        useSchema(SCHEMA_A);
        final AgentRunContext ctx = agentRunService.startRunContext(AgentType.REORDER, "TEST_COMMIT");
        final ApprovalRequest req = approvalService.createApproval(
                AgentType.REORDER, ctx.getRunId(), 1,
                objectMapper.readTree("{\"sku\":\"SKU-A\"}"), "Test", "REORDER", null);

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            approvalService.approve(req.getId(), new ApprovalDecisionRequest());
            // Inside the transaction BEFORE commit: handler MUST NOT have executed yet
            assertEquals(0, stubReorderHandler.invocations.get());
        });

        // After commit: handler executed exactly once
        assertEquals(1, stubReorderHandler.invocations.get());
    }

    @Test
    @DisplayName("Handler failure preserves APPROVED status, sets processed=false, processingError, and logs error")
    void handlerFailurePreservesApprovalAndLogsError() {
        useSchema(SCHEMA_A);
        stubReorderHandler.shouldFail.set(true);

        final AgentRunContext ctx = agentRunService.startRunContext(AgentType.REORDER, "TEST_FAIL");
        final ApprovalRequest req = approvalService.createApproval(
                AgentType.REORDER, ctx.getRunId(), 1,
                objectMapper.readTree("{\"sku\":\"SKU-A\"}"), "Test failure", "REORDER", null);

        approvalService.approve(req.getId(), new ApprovalDecisionRequest());

        final ApprovalResponse after = approvalService.findById(req.getId());
        assertEquals(ApprovalStatus.APPROVED, after.getStatus());
        assertFalse(after.getProcessed());
        assertNotNull(after.getProcessingError());
        assertTrue(after.getProcessingError().contains("Simulated handler failure"));

        final AgentRunResponse run = agentRunService.findById(ctx.getRunId());
        assertEquals(AgentRunStatus.FAILED, run.getStatus());
        final List<AgentRunLogResponse> logs = agentRunService.findLogs(ctx.getRunId());
        assertTrue(logs.stream().anyMatch(l ->
                "HANDLER_FAILED".equals(l.getStepName()) && "FAILED".equals(l.getStatus())));
    }

    @Test
    @DisplayName("AgentRunLog entries survive rollback of surrounding business transaction (REQUIRES_NEW)")
    void logsSurviveOuterRollback() {
        useSchema(SCHEMA_A);
        final AgentRunContext ctx = agentRunService.startRunContext(AgentType.FORECAST, "ROLLBACK_TEST");

        assertThrows(RuntimeException.class, () ->
                new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                    agentRunService.logStep(ctx, "STEP_1", Map.of("k", 1), Map.of("ok", true),
                            "SUCCESS", null, null);
                    throw new RuntimeException("Simulated business rollback");
                }));

        final List<AgentRunLogResponse> logs = agentRunService.findLogs(ctx.getRunId());
        assertEquals(1, logs.size());
        assertEquals("STEP_1", logs.get(0).getStepName());
    }

    @Test
    @DisplayName("Partial unique index prevents duplicate PENDING approvals for same (run_id, step_number)")
    void partialUniqueIndexPreventsDuplicatePending() {
        useSchema(SCHEMA_A);
        final AgentRunContext ctx = agentRunService.startRunContext(AgentType.REORDER, "UNIQUE_TEST");
        approvalService.createApproval(
                AgentType.REORDER, ctx.getRunId(), 1,
                objectMapper.readTree("{}"), "First", "REORDER", null);

        // Bypass service check via repository to verify the PostgreSQL partial unique index itself
        final ApprovalRequest duplicate = ApprovalRequest.builder()
                .agentType(AgentType.REORDER)
                .runId(ctx.getRunId())
                .stepNumber(1)
                .payload(objectMapper.readTree("{}"))
                .status(ApprovalStatus.PENDING)
                .processed(false)
                .build();

        assertThrows(DataIntegrityViolationException.class,
                () -> approvalRequestRepository.saveAndFlush(duplicate));
    }

    @Test
    @DisplayName("Cross-tenant isolation: tenant B cannot see or act on tenant A approvals, runs, or logs")
    void crossTenantIsolation() {
        useSchema(SCHEMA_A);
        final PurchaseOrderRequest proposal = PurchaseOrderRequest.builder()
                .vendorId(vendorAId)
                .reasoning("Tenant A proposal")
                .lines(List.of(PurchaseOrderLineRequest.builder()
                        .productId(productAId).quantity(5).build()))
                .build();
        final ApprovalResponse approvalA = purchaseOrderAgentService.proposePurchaseOrder(proposal, "ISO_TEST");

        useSchema(SCHEMA_B);
        assertEquals(0, approvalService.findAll(null, null, 0, 10).getTotalElements());
        assertEquals(0, agentRunService.findAll(null, null, 0, 10).getTotalElements());
        assertThrows(EntityNotFoundException.class, () -> approvalService.findById(approvalA.getId()));
        assertThrows(EntityNotFoundException.class, () -> agentRunService.findById(approvalA.getRunId()));
        assertThrows(EntityNotFoundException.class, () -> agentRunService.findLogs(approvalA.getRunId()));
        assertThrows(EntityNotFoundException.class,
                () -> approvalService.approve(approvalA.getId(), new ApprovalDecisionRequest()));
    }

    @Test
    @DisplayName("Concurrent approve decisions allow exactly one winner, reject loser with 409-equivalent, and write no orphan audit logs")
    void concurrentApproveAllowsOnlyOneWinner() throws InterruptedException {
        useSchema(SCHEMA_A);
        final AgentRunContext ctx = agentRunService.startRunContext(AgentType.REORDER, "CONCURRENT_TEST");
        final ApprovalRequest req = approvalService.createApproval(
                AgentType.REORDER, ctx.getRunId(), 1,
                objectMapper.readTree("{\"sku\":\"SKU-A\"}"), "Concurrency test", "REORDER", null);

        final CountDownLatch ready = new CountDownLatch(2);
        final CountDownLatch start = new CountDownLatch(1);
        final AtomicInteger successes = new AtomicInteger(0);
        final List<Throwable> failures = new CopyOnWriteArrayList<>();

        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            for (int i = 0; i < 2; i++) {
                pool.submit(() -> {
                    try {
                        useSchema(SCHEMA_A);
                        ready.countDown();
                        start.await(5, TimeUnit.SECONDS);
                        approvalService.approve(req.getId(), new ApprovalDecisionRequest());
                        successes.incrementAndGet();
                    } catch (final Throwable t) {
                        failures.add(t);
                    } finally {
                        TenantContext.clearCurrentTenant();
                    }
                });
            }
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            pool.shutdown();
            assertTrue(pool.awaitTermination(15, TimeUnit.SECONDS));
        }

        assertEquals(1, successes.get());
        assertEquals(1, failures.size());
        final Throwable loser = failures.get(0);
        assertTrue(loser instanceof ObjectOptimisticLockingFailureException
                        || loser instanceof IllegalStateException,
                "Expected optimistic locking or state conflict, got " + loser.getClass());
        assertEquals(1, stubReorderHandler.invocations.get());

        useSchema(SCHEMA_A);
        final List<AgentRunLogResponse> logs = agentRunService.findLogs(ctx.getRunId());
        final long grantedCount = logs.stream()
                .filter(l -> "APPROVAL_GRANTED".equals(l.getStepName()))
                .count();
        assertEquals(1, grantedCount);
        final long distinctSteps = logs.stream().map(AgentRunLogResponse::getStepNumber).distinct().count();
        assertEquals(logs.size(), distinctSteps);
    }

    @Test
    @DisplayName("Existing draft PO submitted for approval rejects editedPayload (400), supports approve and reject")
    void existingDraftPoSubmitRejectsEditAndSupportsApproveAndReject() {
        useSchema(SCHEMA_A);
        final PurchaseOrderResponse draft1 = purchaseOrderService.create(PurchaseOrderRequest.builder()
                .vendorId(vendorAId)
                .reasoning("Manual draft 1")
                .lines(List.of(PurchaseOrderLineRequest.builder()
                        .productId(productAId).quantity(4).build()))
                .build());
        final PurchaseOrderActionResponse sub1 = purchaseOrderService.submitForApproval(draft1.getId());
        assertNotNull(sub1.getApprovalId());

        // Edited payload must be rejected explicitly (never silently ignored)
        assertThrows(InvalidRequestException.class, () -> approvalService.approve(sub1.getApprovalId(),
                ApprovalDecisionRequest.builder()
                        .editedPayload(objectMapper.readTree("{\"quantity\":99}"))
                        .build()));

        // PO remains PENDING_APPROVAL and ApprovalRequest remains PENDING
        assertEquals(PurchaseOrderStatus.PENDING_APPROVAL,
                purchaseOrderService.findById(draft1.getId()).getStatus());
        assertEquals(ApprovalStatus.PENDING,
                approvalService.findById(sub1.getApprovalId()).getStatus());

        // Approving without editedPayload approves the existing PO
        approvalService.approve(sub1.getApprovalId(),
                ApprovalDecisionRequest.builder().note("Approved as submitted").build());
        assertEquals(PurchaseOrderStatus.APPROVED,
                purchaseOrderService.findById(draft1.getId()).getStatus());

        // Second draft PO: submit and reject -> returns PO to DRAFT with rejectionReason
        final PurchaseOrderResponse draft2 = purchaseOrderService.create(PurchaseOrderRequest.builder()
                .vendorId(vendorAId)
                .reasoning("Manual draft 2")
                .lines(List.of(PurchaseOrderLineRequest.builder()
                        .productId(productAId).quantity(3).build()))
                .build());
        final PurchaseOrderActionResponse sub2 = purchaseOrderService.submitForApproval(draft2.getId());
        approvalService.reject(sub2.getApprovalId(),
                ApprovalDecisionRequest.builder().note("Reduce spend").build());

        final PurchaseOrderResponse rejectedPo = purchaseOrderService.findById(draft2.getId());
        assertEquals(PurchaseOrderStatus.DRAFT, rejectedPo.getStatus());
        assertEquals("Reduce spend", rejectedPo.getRejectionReason());
    }

    @TestConfiguration
    static class StubHandlerConfig {
        @Bean
        StubReorderHandler stubReorderHandler() {
            return new StubReorderHandler();
        }
    }

    static class StubReorderHandler implements ApprovalHandler {
        final AtomicInteger invocations = new AtomicInteger(0);
        final AtomicBoolean shouldFail = new AtomicBoolean(false);

        @Override
        public boolean supports(final AgentType agentType) {
            return agentType == AgentType.REORDER;
        }

        @Override
        public void handle(final ApprovalRequest approvalRequest) {
            invocations.incrementAndGet();
            if (shouldFail.get()) {
                throw new RuntimeException("Simulated handler failure");
            }
        }

        void reset() {
            invocations.set(0);
            shouldFail.set(false);
        }
    }
}
