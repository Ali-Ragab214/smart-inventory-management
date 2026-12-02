package ali.ragab.saas_multi_tennant_app.integration;

import ali.ragab.saas_multi_tennant_app.config.TenantContext;
import ali.ragab.saas_multi_tennant_app.entities.Product;
import ali.ragab.saas_multi_tennant_app.entities.PurchaseOrder;
import ali.ragab.saas_multi_tennant_app.entities.PurchaseOrderSource;
import ali.ragab.saas_multi_tennant_app.entities.PurchaseOrderStatus;
import ali.ragab.saas_multi_tennant_app.entities.Vendor;
import ali.ragab.saas_multi_tennant_app.entities.VendorProduct;
import ali.ragab.saas_multi_tennant_app.repositories.ProductRepository;
import ali.ragab.saas_multi_tennant_app.repositories.PurchaseOrderRepository;
import ali.ragab.saas_multi_tennant_app.repositories.VendorProductRepository;
import ali.ragab.saas_multi_tennant_app.repositories.VendorRepository;
import ali.ragab.saas_multi_tennant_app.requests.PurchaseOrderLineRequest;
import ali.ragab.saas_multi_tennant_app.requests.PurchaseOrderRequest;
import ali.ragab.saas_multi_tennant_app.requests.StockReceiptRequest;
import ali.ragab.saas_multi_tennant_app.responses.PurchaseOrderResponse;
import ali.ragab.saas_multi_tennant_app.responses.VendorPriceHistoryResponse;
import ali.ragab.saas_multi_tennant_app.services.PurchaseOrderService;
import ali.ragab.saas_multi_tennant_app.services.StockLedgerService;
import ali.ragab.saas_multi_tennant_app.services.TenantMigrationService;
import ali.ragab.saas_multi_tennant_app.services.VendorService;
import jakarta.persistence.EntityNotFoundException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.Year;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "app.platform-admin.username=platform-admin",
        "app.platform-admin.email=platform-admin@example.com",
        "app.platform-admin.password=platform-admin",
        "app.tenant-migrations.migrate-on-startup=false"
})
@Testcontainers(disabledWithoutDocker = true)
class PurchaseOrderTenantIsolationIntegrationTest {

    private static final String SCHEMA_A = "tenant_po_a";
    private static final String SCHEMA_B = "tenant_po_b";

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("pgvector/pgvector:pg17");

    @Autowired private TenantMigrationService tenantMigrationService;
    @Autowired private PurchaseOrderService purchaseOrderService;
    @Autowired private PurchaseOrderRepository purchaseOrderRepository;
    @Autowired private VendorRepository vendorRepository;
    @Autowired private VendorProductRepository vendorProductRepository;
    @Autowired private ProductRepository productRepository;
    @Autowired private StockLedgerService stockLedgerService;
    @Autowired private VendorService vendorService;
    @Autowired private JdbcTemplate jdbcTemplate;

    private String vendorAId;
    private String productAId;
    private String vendorBId;
    private String productBId;

    @DynamicPropertySource
    static void databaseProperties(final DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @BeforeEach
    void setUp() {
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

        useSchema(SCHEMA_B);
        final Vendor vendorB = vendorRepository.save(Vendor.builder()
                .name("Vendor B").code("V-B").currency("USD").active(true).build());
        final Product productB = productRepository.save(Product.builder()
                .name("Widget B").reference("SKU-B").alertThreshold(5)
                .price(new BigDecimal("20.00")).unitOfMeasure("UNIT").active(true).build());
        vendorBId = vendorB.getId();
        productBId = productB.getId();
    }

    @AfterEach
    void tearDown() {
        TenantContext.clearCurrentTenant();
    }

    @Test
    @DisplayName("Sequence increments independently per tenant and POs are isolated across schemas")
    void sequenceAndTenantIsolation() {
        final String expectedFirstRef = String.format("PO-%d-000001", Year.now().getValue());

        useSchema(SCHEMA_A);
        final PurchaseOrderResponse poA = purchaseOrderService.create(PurchaseOrderRequest.builder()
                .vendorId(vendorAId)
                .reasoning("Initial restock")
                .lines(List.of(PurchaseOrderLineRequest.builder()
                        .productId(productAId).quantity(10).build()))
                .build());
        assertEquals(expectedFirstRef, poA.getReference());
        assertEquals(new BigDecimal("85.00"), poA.getTotal());

        useSchema(SCHEMA_B);
        final PurchaseOrderResponse poB = purchaseOrderService.create(PurchaseOrderRequest.builder()
                .vendorId(vendorBId)
                .lines(List.of(PurchaseOrderLineRequest.builder()
                        .productId(productBId).quantity(5).unitPrice(new BigDecimal("12.0000")).build()))
                .build());
        assertEquals(expectedFirstRef, poB.getReference());

        // Cross-tenant PO lookup fails with 404
        assertThrows(EntityNotFoundException.class, () -> purchaseOrderService.findById(poA.getId()));
    }

    @Test
    @DisplayName("Cannot approve/find PO from another tenant (EntityNotFoundException)")
    void crossTenantApproveThrowsNotFound() {
        useSchema(SCHEMA_A);
        final PurchaseOrderResponse poA = purchaseOrderService.create(PurchaseOrderRequest.builder()
                .vendorId(vendorAId)
                .lines(List.of(PurchaseOrderLineRequest.builder()
                        .productId(productAId).quantity(5).build()))
                .build());

        useSchema(SCHEMA_B);
        assertThrows(EntityNotFoundException.class, () -> purchaseOrderService.approve(poA.getId(), null));
        assertThrows(EntityNotFoundException.class, () -> purchaseOrderService.create(PurchaseOrderRequest.builder()
                .vendorId(vendorAId)
                .lines(List.of(PurchaseOrderLineRequest.builder()
                        .productId(productBId).quantity(1).unitPrice(BigDecimal.TEN).build()))
                .build()));
    }

    @Test
    @DisplayName("Lifecycle, stock receipt received_quantity update, and vendor price history derivation")
    void lifecycleReceiptAndPriceHistory() {
        useSchema(SCHEMA_A);
        final PurchaseOrderResponse draft = purchaseOrderService.create(PurchaseOrderRequest.builder()
                .vendorId(vendorAId)
                .reasoning("Reorder SKU-A")
                .lines(List.of(PurchaseOrderLineRequest.builder()
                        .productId(productAId).quantity(20).unitPrice(new BigDecimal("8.2500")).build()))
                .build());

        purchaseOrderService.submitForApproval(draft.getId());
        purchaseOrderService.approve(draft.getId(), null);
        final PurchaseOrderResponse finalized = purchaseOrderService.finalize(draft.getId());
        assertEquals(PurchaseOrderStatus.FINALIZED, finalized.getStatus());

        // Stock receipt referencing PO increments received_quantity and stock balance
        stockLedgerService.receiveStock(StockReceiptRequest.builder()
                .productId(productAId)
                .quantity(12)
                .purchaseOrderId(finalized.getId())
                .unitCost(new BigDecimal("8.2500"))
                .build());

        final PurchaseOrderResponse afterReceipt = purchaseOrderService.findById(finalized.getId());
        assertEquals(12, afterReceipt.getLines().get(0).getReceivedQuantity());
        assertEquals(12, stockLedgerService.getBalance(productAId).getOnHand());

        // Vendor price history now includes the finalized PO line price
        final VendorPriceHistoryResponse history = vendorService.getPriceHistory(vendorAId, productAId);
        assertEquals(1, history.getPoPrices().size());
        assertEquals(new BigDecimal("8.2500"), history.getPoPrices().get(0).getPaidPrice());
        assertEquals(finalized.getReference(), history.getPoPrices().get(0).getPoReference());
    }

    @Test
    @DisplayName("Agent-created PO requires ApprovalRequest and rejection returns to DRAFT with reason")
    void agentApprovalAndRejection() {
        useSchema(SCHEMA_A);
        final PurchaseOrderResponse agentPo = purchaseOrderService.create(
                PurchaseOrderRequest.builder()
                        .vendorId(vendorAId)
                        .reasoning("Reorder agent recommendation")
                        .lines(List.of(PurchaseOrderLineRequest.builder()
                                .productId(productAId).quantity(10).build()))
                        .build(),
                PurchaseOrderSource.AGENT);

        purchaseOrderService.submitForApproval(agentPo.getId());
        assertThrows(IllegalStateException.class, () -> purchaseOrderService.approve(agentPo.getId(), null));

        final PurchaseOrderResponse rejected = purchaseOrderService.rejectApproval(agentPo.getId(), "Over budget");
        assertEquals(PurchaseOrderStatus.DRAFT, rejected.getStatus());
        assertEquals("Over budget", rejected.getRejectionReason());
    }

    @Test
    @DisplayName("Optimistic locking (@Version) rejects stale concurrent updates")
    void optimisticLockingRejectsStaleVersion() {
        useSchema(SCHEMA_A);
        final PurchaseOrderResponse created = purchaseOrderService.create(PurchaseOrderRequest.builder()
                .vendorId(vendorAId)
                .lines(List.of(PurchaseOrderLineRequest.builder()
                        .productId(productAId).quantity(5).build()))
                .build());

        final PurchaseOrder staleCopy = purchaseOrderRepository.findByIdAndDeletedFalse(created.getId()).orElseThrow();
        purchaseOrderService.submitForApproval(created.getId()); // increments version in DB

        staleCopy.setNotes("Stale overwrite");
        assertThrows(ObjectOptimisticLockingFailureException.class, () -> purchaseOrderRepository.saveAndFlush(staleCopy));
    }

    private void useSchema(final String schema) {
        TenantContext.setCurrentTenant(schema);
        TenantContext.setCurrentSchema(schema);
    }

    private void dropSchemas() {
        jdbcTemplate.execute("DROP SCHEMA IF EXISTS " + SCHEMA_A + " CASCADE");
        jdbcTemplate.execute("DROP SCHEMA IF EXISTS " + SCHEMA_B + " CASCADE");
    }
}
