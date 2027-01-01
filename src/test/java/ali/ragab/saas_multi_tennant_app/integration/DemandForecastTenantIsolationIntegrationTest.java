package ali.ragab.saas_multi_tennant_app.integration;

import ali.ragab.saas_multi_tennant_app.agents.common.AgentType;
import ali.ragab.saas_multi_tennant_app.agents.common.TenantJobRunner;
import ali.ragab.saas_multi_tennant_app.agents.forecast.DemandForecastAgent;
import ali.ragab.saas_multi_tennant_app.agents.forecast.DemandForecastScheduler;
import ali.ragab.saas_multi_tennant_app.agents.forecast.ForecastConfidence;
import ali.ragab.saas_multi_tennant_app.config.TenantContext;
import ali.ragab.saas_multi_tennant_app.entities.MovementReason;
import ali.ragab.saas_multi_tennant_app.entities.Product;
import ali.ragab.saas_multi_tennant_app.entities.StockMvt;
import ali.ragab.saas_multi_tennant_app.entities.TypeMvt;
import ali.ragab.saas_multi_tennant_app.exceptions.ResourceNotFoundException;
import ali.ragab.saas_multi_tennant_app.repositories.AgentRunLogRepository;
import ali.ragab.saas_multi_tennant_app.repositories.AgentRunRepository;
import ali.ragab.saas_multi_tennant_app.repositories.ApprovalRequestRepository;
import ali.ragab.saas_multi_tennant_app.repositories.ProductRepository;
import ali.ragab.saas_multi_tennant_app.repositories.StockMvtRepository;
import ali.ragab.saas_multi_tennant_app.responses.ForecastResponse;
import ali.ragab.saas_multi_tennant_app.services.DemandForecastService;
import ali.ragab.saas_multi_tennant_app.services.TenantMigrationService;
import jakarta.persistence.EntityNotFoundException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.CacheManager;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(properties = {
        "app.platform-admin.username=platform-admin",
        "app.platform-admin.email=platform-admin@example.com",
        "app.platform-admin.password=platform-admin",
        "app.tenant-migrations.migrate-on-startup=false",
        "app.forecast.scheduler.enabled=false",
        "spring.ai.ollama.init.pull-model-strategy=never"
})
@Testcontainers(disabledWithoutDocker = true)
class DemandForecastTenantIsolationIntegrationTest {

    private static final String SCHEMA_A = "tenant_fc_a";
    private static final String SCHEMA_B = "tenant_fc_b";
    private static final String TENANT_A = "fc-tenant-a";
    private static final String TENANT_B = "fc-tenant-b";

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("pgvector/pgvector:pg17");

    @Autowired private TenantMigrationService tenantMigrationService;
    @Autowired private TenantJobRunner tenantJobRunner;
    @Autowired private DemandForecastAgent demandForecastAgent;
    @Autowired private DemandForecastService demandForecastService;
    @Autowired private ProductRepository productRepository;
    @Autowired private StockMvtRepository stockMvtRepository;
    @Autowired private AgentRunRepository agentRunRepository;
    @Autowired private AgentRunLogRepository agentRunLogRepository;
    @Autowired private ApprovalRequestRepository approvalRequestRepository;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private CacheManager cacheManager;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private ApplicationContext applicationContext;

    @DynamicPropertySource
    static void registerProperties(final DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @BeforeEach
    void setUp() {
        recreateTenant(TENANT_A, "fc_a", SCHEMA_A);
        recreateTenant(TENANT_B, "fc_b", SCHEMA_B);
    }

    @AfterEach
    void tearDown() {
        TenantContext.clearCurrentTenant();
    }

    @Test
    @DisplayName("Scheduler bean is disabled when app.forecast.scheduler.enabled=false")
    void schedulerDisabledInTests() {
        assertFalse(applicationContext.containsBean("demandForecastScheduler"));
        assertTrue(applicationContext.getBeansOfType(DemandForecastScheduler.class).isEmpty());
    }

    @Test
    @DisplayName("Forecast excludes non-sale movements, creates AgentRun/Logs with no approvals, and isolates two tenants")
    void excludesNonSaleMovementsAndIsolatesTenants() {
        final String productA = seedTenantWithSales(TENANT_A, SCHEMA_A, "SKU-118", 21, 5, true);
        final String productB = seedTenantWithSales(TENANT_B, SCHEMA_B, "SKU-999", 10, 2, false);

        final TenantJobRunner.JobRunSummary summary = tenantJobRunner.runForAllActiveTenants(
                "forecast-test",
                tenantId -> demandForecastAgent.runForecast(null, 28, 14, "SCHEDULED_NIGHTLY"));

        assertTrue(summary.succeeded() >= 2);
        assertEquals(0, summary.failed());

        // Verify Tenant A: steady 5/day for 21 observed days (7 leading pre-launch zeros excluded from CV) => HIGH.
        useTenant(TENANT_A, SCHEMA_A);
        final ForecastResponse latestA = demandForecastService.findLatestByProductId(productA);
        assertEquals(ForecastConfidence.HIGH, latestA.getConfidence());
        assertTrue(latestA.getDailyRate().compareTo(BigDecimal.ZERO) > 0);
        assertTrue(latestA.getPredictedDemand().compareTo(BigDecimal.ZERO) > 0);
        // If DAMAGE=999 had leaked in, dailyRate would be huge (> 30).
        assertTrue(latestA.getDailyRate().compareTo(new BigDecimal("10.0000")) < 0);

        assertEquals(1, agentRunRepository.findAll().size());
        assertEquals(AgentType.FORECAST, agentRunRepository.findAll().getFirst().getAgentType());
        assertEquals(1, agentRunLogRepository.findByRunIdOrderByStepNumberAsc(latestA.getRunId()).size());
        assertEquals(0, approvalRequestRepository.findAll().size());

        // Verify Tenant B is isolated and has insufficient history => LOW confidence.
        useTenant(TENANT_B, SCHEMA_B);
        final ForecastResponse latestB = demandForecastService.findLatestByProductId(productB);
        assertEquals(ForecastConfidence.LOW, latestB.getConfidence());
        assertTrue(latestB.getExplanation().contains("insufficient history"));
        assertThrows(EntityNotFoundException.class, () -> demandForecastService.findLatestByProductId(productA));
        assertEquals(1, demandForecastService.findAll(null, true, 0, 10).getTotalElements());
    }

    @Test
    @DisplayName("Latest forecast listing excludes soft-deleted products while keeping their forecast rows")
    void latestListExcludesSoftDeletedProducts() {
        final String deletedProductId = seedTenantWithSales(TENANT_A, SCHEMA_A, "SKU-DEL", 14, 2, false);
        final String activeProductId = seedTenantWithSales(TENANT_A, SCHEMA_A, "SKU-ACT", 14, 3, false);
        useTenant(TENANT_A, SCHEMA_A);

        demandForecastAgent.runForecast(null, 28, 14, "MANUAL_API");

        jdbcTemplate.update("UPDATE " + SCHEMA_A + ".products SET deleted = true WHERE id = ?", deletedProductId);

        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM " + SCHEMA_A + ".demand_forecasts WHERE product_id = ?",
                Integer.class, deletedProductId));

        final var page = demandForecastService.findAll(null, true, 0, 10);
        assertEquals(1, page.getContent().size());
        assertEquals(1, page.getTotalElements());
        assertEquals(activeProductId, page.getContent().getFirst().getProductId());

        final var filtered = demandForecastService.findAll(deletedProductId, true, 0, 10);
        assertTrue(filtered.getContent().isEmpty());
        assertEquals(0, filtered.getTotalElements());
    }

    private String seedTenantWithSales(
            final String tenantId,
            final String schema,
            final String sku,
            final int daysOfSales,
            final int dailyQty,
            final boolean addNonSaleMovements) {
        useTenant(tenantId, schema);
        return new TransactionTemplate(transactionManager).execute(status -> {
            final Product product = productRepository.saveAndFlush(Product.builder()
                    .name("Product " + sku)
                    .reference(sku)
                    .alertThreshold(10)
                    .price(new BigDecimal("10.00"))
                    .active(true)
                    .build());

            final LocalDate today = LocalDate.now();
            for (int i = 0; i < daysOfSales; i++) {
                stockMvtRepository.save(StockMvt.builder()
                        .product(product)
                        .typeMvt(TypeMvt.OUT)
                        .reason(MovementReason.SALE)
                        .quantity(dailyQty)
                        .dateMvt(today.minusDays(i))
                        .occurredAt(Instant.now().minusSeconds(i * 60L))
                        .build());
            }
            if (addNonSaleMovements) {
                stockMvtRepository.save(StockMvt.builder()
                        .product(product).typeMvt(TypeMvt.OUT).reason(MovementReason.DAMAGE)
                        .quantity(999).dateMvt(today).occurredAt(Instant.now()).build());
                stockMvtRepository.save(StockMvt.builder()
                        .product(product).typeMvt(TypeMvt.OUT).reason(MovementReason.COUNT_ADJUSTMENT)
                        .quantity(500).dateMvt(today).occurredAt(Instant.now()).build());
                stockMvtRepository.save(StockMvt.builder()
                        .product(product).typeMvt(TypeMvt.OUT).reason(MovementReason.MANUAL_ADJUSTMENT)
                        .quantity(300).dateMvt(today).occurredAt(Instant.now()).build());
            }
            return product.getId();
        });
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
                        + "VALUES (?, false, now(), ?, 'Forecast Test', 'test-only', ?, ?, 'Forecast Test', ?, 'ACTIVE')",
                tenantId, "admin-" + companyCode + "@example.com", "user-" + companyCode,
                companyCode, companyCode + "@example.com");
        final var cache = cacheManager.getCache("tenantSchemas");
        if (cache != null) {
            cache.evict(tenantId);
        }
        jdbcTemplate.execute("CREATE SCHEMA \"" + schema + "\"");
        tenantMigrationService.migrateSchema(schema);
    }
}
