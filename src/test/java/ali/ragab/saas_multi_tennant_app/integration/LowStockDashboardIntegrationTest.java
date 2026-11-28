package ali.ragab.saas_multi_tennant_app.integration;

import ali.ragab.saas_multi_tennant_app.config.TenantContext;
import ali.ragab.saas_multi_tennant_app.entities.Product;
import ali.ragab.saas_multi_tennant_app.repositories.ProductRepository;
import ali.ragab.saas_multi_tennant_app.requests.StockReceiptRequest;
import ali.ragab.saas_multi_tennant_app.responses.LowStockItemResponse;
import ali.ragab.saas_multi_tennant_app.services.DashboardService;
import ali.ragab.saas_multi_tennant_app.services.StockLedgerService;
import ali.ragab.saas_multi_tennant_app.services.TenantMigrationService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "app.platform-admin.username=platform-admin",
        "app.platform-admin.email=platform-admin@example.com",
        "app.platform-admin.password=platform-admin",
        "app.tenant-migrations.migrate-on-startup=false"
})
@Testcontainers(disabledWithoutDocker = true)
class LowStockDashboardIntegrationTest {

    private static final String SCHEMA_A = "tenant_dash_a";
    private static final String SCHEMA_B = "tenant_dash_b";

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("pgvector/pgvector:pg17");

    @Autowired private TenantMigrationService tenantMigrationService;
    @Autowired private DashboardService dashboardService;
    @Autowired private StockLedgerService stockLedgerService;
    @Autowired private ProductRepository productRepository;
    @Autowired private JdbcTemplate jdbcTemplate;

    private String productLowId;     // alertThreshold=10, will receive 5 (below threshold)
    private String productAtId;      // alertThreshold=10, will receive 10 (at threshold — boundary)
    private String productAboveId;   // alertThreshold=10, will receive 11 (above threshold — excluded)
    private String productNoBalId;   // alertThreshold=5, no stock balance row (on_hand = 0, included)
    private String productBId;       // schema B product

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

        // Schema A products
        useSchema(SCHEMA_A);
        productLowId = productRepository.save(Product.builder()
                .name("Low Stock Widget")
                .reference("SKU-LOW")
                .description("Below threshold")
                .alertThreshold(10)
                .price(new BigDecimal("10.00"))
                .unitOfMeasure("UNIT").active(true).build()).getId();

        productAtId = productRepository.save(Product.builder()
                .name("Boundary Widget")
                .reference("SKU-BOUNDARY")
                .description("At threshold")
                .alertThreshold(10)
                .price(new BigDecimal("10.00"))
                .unitOfMeasure("UNIT").active(true).build()).getId();

        productAboveId = productRepository.save(Product.builder()
                .name("OK Widget")
                .reference("SKU-OK")
                .description("Above threshold")
                .alertThreshold(10)
                .price(new BigDecimal("10.00"))
                .unitOfMeasure("UNIT").active(true).build()).getId();

        productNoBalId = productRepository.save(Product.builder()
                .name("No Balance Widget")
                .reference("SKU-NOBAL")
                .description("No stock balance row")
                .alertThreshold(5)
                .price(new BigDecimal("10.00"))
                .unitOfMeasure("UNIT").active(true).build()).getId();

        // Receive stock for Low, Boundary, Above — but NOT for NoBalance
        stockLedgerService.receiveStock(StockReceiptRequest.builder()
                .productId(productLowId).quantity(5).build());
        stockLedgerService.receiveStock(StockReceiptRequest.builder()
                .productId(productAtId).quantity(10).build());
        stockLedgerService.receiveStock(StockReceiptRequest.builder()
                .productId(productAboveId).quantity(11).build());

        // Schema B
        useSchema(SCHEMA_B);
        productBId = productRepository.save(Product.builder()
                .name("Other Tenant Widget")
                .reference("SKU-B")
                .description("Schema B product")
                .alertThreshold(5)
                .price(new BigDecimal("10.00"))
                .unitOfMeasure("UNIT").active(true).build()).getId();
    }

    @AfterEach
    void cleanUp() {
        TenantContext.clearCurrentTenant();
        dropSchemas();
    }

    @Test
    @DisplayName("on_hand == threshold is included in low-stock (boundary)")
    void boundaryAtThresholdIncluded() {
        useSchema(SCHEMA_A);
        final List<LowStockItemResponse> items = dashboardService.getLowStockItems(null);

        assertTrue(items.stream().anyMatch(i -> i.getProductId().equals(productAtId)),
                "Product at exactly threshold should be included");
    }

    @Test
    @DisplayName("on_hand == threshold + 1 is excluded from low-stock")
    void aboveThresholdExcluded() {
        useSchema(SCHEMA_A);
        final List<LowStockItemResponse> items = dashboardService.getLowStockItems(null);

        assertFalse(items.stream().anyMatch(i -> i.getProductId().equals(productAboveId)),
                "Product above threshold should NOT be included");
    }

    @Test
    @DisplayName("Product with no balance row is treated as on_hand=0 and included")
    void noBalanceRowTreatedAsZeroIncluded() {
        useSchema(SCHEMA_A);
        final List<LowStockItemResponse> items = dashboardService.getLowStockItems(null);

        final var noBalItem = items.stream()
                .filter(i -> i.getProductId().equals(productNoBalId))
                .findFirst();
        assertTrue(noBalItem.isPresent(), "Product without balance row should be included");
        assertEquals(0, noBalItem.get().getOnHand());
        assertEquals(5, noBalItem.get().getReorderPoint());
        assertEquals("SKU-NOBAL", noBalItem.get().getSku());
    }

    @Test
    @DisplayName("Results sorted by severity (on_hand/threshold ratio ascending, then SKU)")
    void sortedBySeverity() {
        useSchema(SCHEMA_A);
        final List<LowStockItemResponse> items = dashboardService.getLowStockItems(null);

        // Most severe first: NoBalance (0/5=0.0), then Low (5/10=0.5), then Boundary (10/10=1.0)
        assertTrue(items.size() >= 3, "Expected at least 3 low-stock items");

        // Verify ordering: severity ratio should be non-decreasing
        for (int i = 1; i < items.size(); i++) {
            final double prevRatio = ratio(items.get(i - 1));
            final double currRatio = ratio(items.get(i));
            assertTrue(prevRatio <= currRatio,
                    "Items should be sorted by severity: " + items.get(i - 1).getSku()
                            + " (" + prevRatio + ") should come before " + items.get(i).getSku()
                            + " (" + currRatio + ")");
        }
    }

    @Test
    @DisplayName("Forecast fields are null (no P5-T1)")
    void forecastFieldsAreNull() {
        useSchema(SCHEMA_A);
        final List<LowStockItemResponse> items = dashboardService.getLowStockItems(null);

        assertFalse(items.isEmpty());
        for (final LowStockItemResponse item : items) {
            assertNull(item.getDaysOfCover(), "daysOfCover should be null until P5-T1");
            assertNull(item.getForecastDailyRate(), "forecastDailyRate should be null until P5-T1");
            assertNull(item.getTrendPct(), "trendPct should be null until P5-T1");
            assertNull(item.getSuggestedOrderQty(), "suggestedOrderQty should be null until P5-T1");
        }
    }

    @Test
    @DisplayName("limit parameter restricts result count")
    void limitRestrictsResultCount() {
        useSchema(SCHEMA_A);
        final List<LowStockItemResponse> all = dashboardService.getLowStockItems(null);
        assertTrue(all.size() >= 2, "Need at least 2 items for limit test");

        final List<LowStockItemResponse> limited = dashboardService.getLowStockItems(1);
        assertEquals(1, limited.size());
        // The most severe item should be first
        assertEquals(all.get(0).getProductId(), limited.get(0).getProductId());
    }

    @Test
    @DisplayName("Cross-tenant isolation: low-stock in schema A not visible in schema B")
    void crossTenantIsolation() {
        useSchema(SCHEMA_B);
        final List<LowStockItemResponse> bItems = dashboardService.getLowStockItems(null);

        // Schema B has one product (SKU-B) with alertThreshold=5 and no stock → included
        assertTrue(bItems.stream().anyMatch(i -> i.getProductId().equals(productBId)));
        // None of schema A's products should appear
        assertFalse(bItems.stream().anyMatch(i -> i.getProductId().equals(productLowId)));
        assertFalse(bItems.stream().anyMatch(i -> i.getProductId().equals(productAtId)));
        assertFalse(bItems.stream().anyMatch(i -> i.getProductId().equals(productNoBalId)));
    }

    @Test
    @DisplayName("Response includes sku, name, reorderPoint fields per P1-T3 spec")
    void responseIncludesSpecFields() {
        useSchema(SCHEMA_A);
        final List<LowStockItemResponse> items = dashboardService.getLowStockItems(null);

        final var lowItem = items.stream()
                .filter(i -> i.getProductId().equals(productLowId))
                .findFirst()
                .orElseThrow();

        assertEquals("SKU-LOW", lowItem.getSku());
        assertEquals("Low Stock Widget", lowItem.getName());
        assertEquals(5, lowItem.getOnHand());
        assertEquals(10, lowItem.getReorderPoint());
        assertEquals(5, lowItem.getShortfall());
        // Backward-compat fields
        assertEquals("Low Stock Widget", lowItem.getProductName());
        assertEquals("SKU-LOW", lowItem.getProductReference());
        assertEquals(10, lowItem.getAlertThreshold());
    }

    @Test
    @DisplayName("alertThreshold=0 with no balance row is treated as on_hand=0 and included")
    void zeroThresholdNoBalanceIncluded() {
        useSchema(SCHEMA_A);
        final String zeroThreshNoBalId = productRepository.save(Product.builder()
                .name("Zero Threshold No Balance")
                .reference("SKU-ZERO-NOBAL")
                .description("Threshold 0, no balance row")
                .alertThreshold(0)
                .price(new BigDecimal("10.00"))
                .unitOfMeasure("UNIT").active(true).build()).getId();

        final String zeroThreshWithStockId = productRepository.save(Product.builder()
                .name("Zero Threshold With Stock")
                .reference("SKU-ZERO-OK")
                .description("Threshold 0, on_hand=1")
                .alertThreshold(0)
                .price(new BigDecimal("10.00"))
                .unitOfMeasure("UNIT").active(true).build()).getId();

        stockLedgerService.receiveStock(StockReceiptRequest.builder()
                .productId(zeroThreshWithStockId).quantity(1).build());

        final List<LowStockItemResponse> items = dashboardService.getLowStockItems(null);
        final var noBalMatch = items.stream()
                .filter(i -> i.getProductId().equals(zeroThreshNoBalId))
                .findFirst();
        assertTrue(noBalMatch.isPresent(), "Product with alertThreshold=0 and no balance row should be included (0 <= 0)");
        assertEquals(0, noBalMatch.get().getOnHand());
        assertEquals(0, noBalMatch.get().getReorderPoint());
        assertFalse(items.stream().anyMatch(i -> i.getProductId().equals(zeroThreshWithStockId)),
                "Product with alertThreshold=0 and on_hand=1 should NOT be included (1 > 0)");
    }

    private double ratio(final LowStockItemResponse item) {
        final int threshold = item.getReorderPoint() != null && item.getReorderPoint() > 0
                ? item.getReorderPoint() : 1;
        return (double) item.getOnHand() / threshold;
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
