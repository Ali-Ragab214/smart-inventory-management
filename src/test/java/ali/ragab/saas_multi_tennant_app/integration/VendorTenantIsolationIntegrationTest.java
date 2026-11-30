package ali.ragab.saas_multi_tennant_app.integration;

import ali.ragab.saas_multi_tennant_app.common.PageResponse;
import ali.ragab.saas_multi_tennant_app.config.TenantContext;
import ali.ragab.saas_multi_tennant_app.entities.Product;
import ali.ragab.saas_multi_tennant_app.entities.Vendor;
import ali.ragab.saas_multi_tennant_app.entities.VendorNegotiationProfile;
import ali.ragab.saas_multi_tennant_app.entities.VendorProduct;
import ali.ragab.saas_multi_tennant_app.exceptions.DuplicateResourceException;
import ali.ragab.saas_multi_tennant_app.repositories.ProductRepository;
import ali.ragab.saas_multi_tennant_app.repositories.VendorNegotiationProfileRepository;
import ali.ragab.saas_multi_tennant_app.repositories.VendorProductRepository;
import ali.ragab.saas_multi_tennant_app.repositories.VendorRepository;
import ali.ragab.saas_multi_tennant_app.requests.VendorNegotiationProfileRequest;
import ali.ragab.saas_multi_tennant_app.requests.VendorProductRequest;
import ali.ragab.saas_multi_tennant_app.requests.VendorRequest;
import ali.ragab.saas_multi_tennant_app.responses.VendorNegotiationProfileResponse;
import ali.ragab.saas_multi_tennant_app.responses.VendorPriceHistoryResponse;
import ali.ragab.saas_multi_tennant_app.responses.VendorProductResponse;
import ali.ragab.saas_multi_tennant_app.responses.VendorResponse;
import ali.ragab.saas_multi_tennant_app.services.TenantMigrationService;
import ali.ragab.saas_multi_tennant_app.services.VendorService;
import jakarta.persistence.EntityNotFoundException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "app.platform-admin.username=platform-admin",
        "app.platform-admin.email=platform-admin@example.com",
        "app.platform-admin.password=platform-admin",
        "app.tenant-migrations.migrate-on-startup=false"
})
@Testcontainers(disabledWithoutDocker = true)
class VendorTenantIsolationIntegrationTest {

    private static final String SCHEMA_A = "tenant_vend_a";
    private static final String SCHEMA_B = "tenant_vend_b";

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("pgvector/pgvector:pg17");

    @Autowired private TenantMigrationService tenantMigrationService;
    @Autowired private VendorService vendorService;
    @Autowired private VendorRepository vendorRepository;
    @Autowired private VendorProductRepository vendorProductRepository;
    @Autowired private VendorNegotiationProfileRepository negotiationProfileRepository;
    @Autowired private ProductRepository productRepository;
    @Autowired private JdbcTemplate jdbcTemplate;

    private String productAId;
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
        productAId = productRepository.save(Product.builder()
                .name("Widget A").reference("SKU-A").alertThreshold(5)
                .price(new BigDecimal("10.00")).unitOfMeasure("UNIT").active(true).build()).getId();

        useSchema(SCHEMA_B);
        productBId = productRepository.save(Product.builder()
                .name("Widget B").reference("SKU-B").alertThreshold(5)
                .price(new BigDecimal("20.00")).unitOfMeasure("UNIT").active(true).build()).getId();

        TenantContext.clearCurrentTenant();
    }

    @AfterEach
    void tearDown() {
        TenantContext.clearCurrentTenant();
    }

    @Test
    @DisplayName("Flyway V5 creates vendors, vendor_products, and vendor_negotiation_profiles in both tenant schemas")
    void flywayV5AppliedToTenantSchemas() {
        Integer countA = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = ? AND table_name IN ('vendors','vendor_products','vendor_negotiation_profiles')",
                Integer.class, SCHEMA_A);
        Integer countB = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = ? AND table_name IN ('vendors','vendor_products','vendor_negotiation_profiles')",
                Integer.class, SCHEMA_B);

        assertEquals(3, countA);
        assertEquals(3, countB);
    }

    @Test
    @DisplayName("Cross-tenant isolation for vendors, vendor products, and negotiation profiles")
    void crossTenantIsolation() {
        // Create vendor + catalog + profile in Tenant A
        useSchema(SCHEMA_A);
        VendorResponse vendorA = vendorService.create(VendorRequest.builder()
                .name("Alpha Supplier").code("SUP-01").defaultLeadTimeDays(4).currency("USD").build());
        VendorProductResponse vpA = vendorService.addVendorProduct(vendorA.getId(), VendorProductRequest.builder()
                .productId(productAId).unitPrice(new BigDecimal("9.5000")).minOrderQty(2).leadTimeDays(3).build());
        vendorService.upsertNegotiationProfile(vendorA.getId(), VendorNegotiationProfileRequest.builder()
                .floorPriceRatio(new BigDecimal("0.8800")).concessionRate(new BigDecimal("0.0400"))
                .maxRoundsDefault(3).active(true).build());

        assertNotNull(vpA.getId());

        // Switch to Tenant B: cannot see or mutate Tenant A's data, and can reuse same code SUP-01
        useSchema(SCHEMA_B);
        PageResponse<VendorResponse> listB = vendorService.findAll(0, 10, null);
        assertEquals(0, listB.getTotalElements());
        assertThrows(EntityNotFoundException.class, () -> vendorService.findById(vendorA.getId()));
        assertThrows(EntityNotFoundException.class, () -> vendorService.update(vendorA.getId(),
                VendorRequest.builder().name("Hacked").code("SUP-01").build()));
        assertThrows(EntityNotFoundException.class, () -> vendorService.delete(vendorA.getId()));
        assertThrows(EntityNotFoundException.class, () -> vendorService.findVendorProducts(vendorA.getId()));
        assertThrows(EntityNotFoundException.class, () -> vendorService.getPriceHistory(vendorA.getId(), productAId));
        assertThrows(EntityNotFoundException.class, () -> vendorService.upsertNegotiationProfile(vendorA.getId(),
                VendorNegotiationProfileRequest.builder().maxRoundsDefault(5).build()));
        assertTrue(negotiationProfileRepository.findById(vendorA.getId()).isEmpty());

        // Tenant B can create its own vendor with the exact same code SUP-01
        VendorResponse vendorB = vendorService.create(VendorRequest.builder()
                .name("Beta Supplier").code("SUP-01").build());
        assertNotEquals(vendorA.getId(), vendorB.getId());
    }

    @Test
    @DisplayName("Soft-delete allows re-creating vendor with same code and preserves partial unique index")
    void softDeleteAndRecreateVendorCode() {
        useSchema(SCHEMA_A);
        VendorResponse v1 = vendorService.create(VendorRequest.builder()
                .name("Vendor One").code("REUSE-01").build());

        // Duplicate while active -> 409 DuplicateResourceException
        assertThrows(DuplicateResourceException.class, () -> vendorService.create(VendorRequest.builder()
                .name("Vendor Two").code("REUSE-01").build()));

        // Soft-delete v1
        vendorService.delete(v1.getId());
        assertThrows(EntityNotFoundException.class, () -> vendorService.findById(v1.getId()));

        // Re-create with same code succeeds thanks to partial unique index WHERE deleted = false
        VendorResponse v2 = vendorService.create(VendorRequest.builder()
                .name("Vendor One Reborn").code("REUSE-01").build());
        assertNotEquals(v1.getId(), v2.getId());
    }

    @Test
    @DisplayName("Negotiation profile persists floorPriceRatio and concessionRate in DB while omitting from response")
    void negotiationProfilePersistsAndUpdatesInDb() {
        useSchema(SCHEMA_A);
        VendorResponse v = vendorService.create(VendorRequest.builder().name("Neg Vendor").code("NEG-1").build());

        VendorNegotiationProfileResponse created = vendorService.upsertNegotiationProfile(v.getId(),
                VendorNegotiationProfileRequest.builder()
                        .floorPriceRatio(new BigDecimal("0.8500"))
                        .concessionRate(new BigDecimal("0.0500"))
                        .maxRoundsDefault(4)
                        .active(true)
                        .build());
        assertEquals(4, created.getMaxRoundsDefault());

        VendorNegotiationProfile persisted = negotiationProfileRepository.findById(v.getId()).orElseThrow();
        assertEquals(0, new BigDecimal("0.8500").compareTo(persisted.getFloorPriceRatio()));
        assertEquals(0, new BigDecimal("0.0500").compareTo(persisted.getConcessionRate()));

        // Update existing profile
        VendorNegotiationProfileResponse updated = vendorService.upsertNegotiationProfile(v.getId(),
                VendorNegotiationProfileRequest.builder()
                        .floorPriceRatio(new BigDecimal("0.9000"))
                        .concessionRate(new BigDecimal("0.0300"))
                        .maxRoundsDefault(6)
                        .active(false)
                        .build());
        assertEquals(6, updated.getMaxRoundsDefault());
        assertFalse(updated.getActive());

        VendorNegotiationProfile reloaded = negotiationProfileRepository.findById(v.getId()).orElseThrow();
        assertEquals(0, new BigDecimal("0.9000").compareTo(reloaded.getFloorPriceRatio()));
        assertEquals(6, reloaded.getMaxRoundsDefault());
    }

    @Test
    @DisplayName("Price history returns catalog price and empty poPrices")
    void priceHistoryIntegration() {
        useSchema(SCHEMA_A);
        VendorResponse v = vendorService.create(VendorRequest.builder().name("Price Vendor").code("PRC-1").build());
        vendorService.addVendorProduct(v.getId(), VendorProductRequest.builder()
                .productId(productAId)
                .unitPrice(new BigDecimal("42.1250"))
                .currency("EUR")
                .validFrom(LocalDate.of(2026, 1, 1))
                .validTo(LocalDate.of(2026, 12, 31))
                .build());

        VendorPriceHistoryResponse history = vendorService.getPriceHistory(v.getId(), productAId);
        assertEquals(0, new BigDecimal("42.1250").compareTo(history.getListPrice()));
        assertEquals("EUR", history.getCurrency());
        assertTrue(history.getPoPrices().isEmpty());
    }

    @Test
    @DisplayName("PostgreSQL enforces unique, foreign key, and check constraints on vendor tables")
    void databaseConstraintsEnforced() {
        useSchema(SCHEMA_A);
        Vendor v = vendorRepository.save(Vendor.builder()
                .name("Constraint Vendor").code("CONST-1").currency("USD").active(true).build());
        Product p = productRepository.findByIdAndDeletedFalse(productAId).orElseThrow();

        // Duplicate active vendor code at DB level
        assertThrows(DataIntegrityViolationException.class, () -> {
            vendorRepository.saveAndFlush(Vendor.builder()
                    .name("Dup").code("CONST-1").currency("USD").active(true).build());
        });

        // Duplicate active (vendor_id, product_id) at DB level
        vendorProductRepository.saveAndFlush(VendorProduct.builder()
                .vendor(v).product(p).unitPrice(new BigDecimal("10.0000"))
                .currency("USD").minOrderQty(1).active(true).build());
        assertThrows(DataIntegrityViolationException.class, () -> {
            vendorProductRepository.saveAndFlush(VendorProduct.builder()
                    .vendor(v).product(p).unitPrice(new BigDecimal("12.0000"))
                    .currency("USD").minOrderQty(1).active(true).build());
        });

        // CHECK constraints on vendor_products (unit_price > 0, lead_time_days >= 0, min_order_qty >= 1)
        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update(
                "INSERT INTO " + SCHEMA_A + ".vendor_products (id, vendor_id, product_id, unit_price, currency, min_order_qty, active, created_by, deleted) VALUES ('bad-price', ?, ?, 0, 'USD', 1, true, 'test', false)",
                v.getId(), productAId));
        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update(
                "INSERT INTO " + SCHEMA_A + ".vendor_products (id, vendor_id, product_id, unit_price, currency, lead_time_days, min_order_qty, active, created_by, deleted) VALUES ('bad-lt', ?, ?, 10, 'USD', -1, 1, true, 'test', false)",
                v.getId(), productAId));
        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update(
                "INSERT INTO " + SCHEMA_A + ".vendor_products (id, vendor_id, product_id, unit_price, currency, min_order_qty, active, created_by, deleted) VALUES ('bad-moq', ?, ?, 10, 'USD', 0, true, 'test', false)",
                v.getId(), productAId));

        // Foreign key constraint on vendor_products.product_id
        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update(
                "INSERT INTO " + SCHEMA_A + ".vendor_products (id, vendor_id, product_id, unit_price, currency, min_order_qty, active, created_by, deleted) VALUES ('bad-fk', ?, 'nonexistent-prod', 10, 'USD', 1, true, 'test', false)",
                v.getId()));

        // CHECK constraints on vendor_negotiation_profiles
        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update(
                "INSERT INTO " + SCHEMA_A + ".vendor_negotiation_profiles (vendor_id, floor_price_ratio, active) VALUES (?, 1.5000, true)",
                v.getId()));
        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update(
                "INSERT INTO " + SCHEMA_A + ".vendor_negotiation_profiles (vendor_id, max_rounds_default, active) VALUES (?, 0, true)",
                v.getId()));

        // V6 case-insensitive unique vendor code at DB level
        assertThrows(DataIntegrityViolationException.class, () -> {
            vendorRepository.saveAndFlush(Vendor.builder()
                    .name("Case Dup").code("const-1").currency("USD").active(true).build());
        });

        // V6 CHECK constraints: vendors.default_lead_time_days >= 0 and vendor_products.valid_to >= valid_from
        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update(
                "INSERT INTO " + SCHEMA_A + ".vendors (id, name, code, default_lead_time_days, currency, active, created_by, deleted) VALUES ('bad-vlt', 'Bad', 'BAD-VLT', -1, 'USD', true, 'test', false)"));
        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update(
                "INSERT INTO " + SCHEMA_A + ".vendor_products (id, vendor_id, product_id, unit_price, currency, min_order_qty, active, valid_from, valid_to, created_by, deleted) VALUES ('bad-dates', ?, ?, 10, 'USD', 1, true, '2026-06-01', '2026-05-01', 'test', false)",
                v.getId(), productAId));
    }

    @Test
    @DisplayName("findActiveByProductId excludes inactive or deleted vendors and inactive products")
    void findActiveByProductIdExcludesInactiveOrDeleted() {
        useSchema(SCHEMA_A);
        Product activeProd = productRepository.findByIdAndDeletedFalse(productAId).orElseThrow();
        Product inactiveProd = productRepository.save(Product.builder()
                .name("Inactive Prod").reference("SKU-INACT").alertThreshold(5)
                .price(new BigDecimal("10.00")).unitOfMeasure("UNIT").active(false).build());

        Vendor activeVendor = vendorRepository.save(Vendor.builder()
                .name("Active V").code("ACT-V").currency("USD").active(true).build());
        Vendor inactiveVendor = vendorRepository.save(Vendor.builder()
                .name("Inactive V").code("INACT-V").currency("USD").active(false).build());
        Vendor deletedVendor = vendorRepository.save(Vendor.builder()
                .name("Deleted V").code("DEL-V").currency("USD").active(true).build());

        vendorProductRepository.saveAndFlush(VendorProduct.builder()
                .vendor(activeVendor).product(activeProd).unitPrice(new BigDecimal("10.00"))
                .currency("USD").minOrderQty(1).active(true).build());
        vendorProductRepository.saveAndFlush(VendorProduct.builder()
                .vendor(inactiveVendor).product(activeProd).unitPrice(new BigDecimal("9.00"))
                .currency("USD").minOrderQty(1).active(true).build());
        vendorProductRepository.saveAndFlush(VendorProduct.builder()
                .vendor(deletedVendor).product(activeProd).unitPrice(new BigDecimal("8.00"))
                .currency("USD").minOrderQty(1).active(true).build());
        vendorProductRepository.saveAndFlush(VendorProduct.builder()
                .vendor(activeVendor).product(inactiveProd).unitPrice(new BigDecimal("7.00"))
                .currency("USD").minOrderQty(1).active(true).build());

        vendorRepository.delete(deletedVendor);

        List<VendorProduct> activeForActiveProd = vendorProductRepository.findActiveByProductId(activeProd.getId());
        assertEquals(1, activeForActiveProd.size());
        assertEquals(activeVendor.getId(), activeForActiveProd.get(0).getVendor().getId());

        List<VendorProduct> activeForInactiveProd = vendorProductRepository.findActiveByProductId(inactiveProd.getId());
        assertTrue(activeForInactiveProd.isEmpty());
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
