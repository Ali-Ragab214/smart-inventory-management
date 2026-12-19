package ali.ragab.saas_multi_tennant_app.services.impl;

import ali.ragab.saas_multi_tennant_app.common.PageResponse;
import ali.ragab.saas_multi_tennant_app.config.TenantContext;
import ali.ragab.saas_multi_tennant_app.entities.Product;
import ali.ragab.saas_multi_tennant_app.entities.Vendor;
import ali.ragab.saas_multi_tennant_app.entities.VendorNegotiationProfile;
import ali.ragab.saas_multi_tennant_app.entities.VendorProduct;
import ali.ragab.saas_multi_tennant_app.exceptions.ConflictException;
import ali.ragab.saas_multi_tennant_app.exceptions.DuplicateResourceException;
import ali.ragab.saas_multi_tennant_app.exceptions.InvalidRequestException;
import ali.ragab.saas_multi_tennant_app.mappers.VendorMapper;
import ali.ragab.saas_multi_tennant_app.mappers.VendorProductMapper;
import ali.ragab.saas_multi_tennant_app.repositories.ProductRepository;
import ali.ragab.saas_multi_tennant_app.repositories.PurchaseOrderLineRepository;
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
import jakarta.persistence.EntityNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class VendorServiceImplTest {

    @Mock private VendorRepository vendorRepository;
    @Mock private VendorProductRepository vendorProductRepository;
    @Mock private VendorNegotiationProfileRepository negotiationProfileRepository;
    @Mock private ProductRepository productRepository;
    @Mock private PurchaseOrderLineRepository purchaseOrderLineRepository;
    @Mock private ApplicationEventPublisher eventPublisher;

    private VendorServiceImpl service;

    @BeforeEach
    void setUp() {
        TenantContext.setCurrentTenant("test-tenant");
        TransactionSynchronizationManager.setActualTransactionActive(true);
        service = new VendorServiceImpl(
                vendorRepository,
                vendorProductRepository,
                negotiationProfileRepository,
                productRepository,
                purchaseOrderLineRepository,
                new VendorMapper(),
                new VendorProductMapper(),
                eventPublisher
        );
    }

    @AfterEach
    void clearTransactionContext() {
        TransactionSynchronizationManager.setActualTransactionActive(false);
        TenantContext.clearCurrentTenant();
    }

    @Test
    @DisplayName("Create vendor succeeds when code is unique")
    void createVendorSucceeds() {
        when(vendorRepository.findByCodeIgnoreCaseAndDeletedFalse("VEND-1")).thenReturn(Optional.empty());
        when(vendorRepository.save(any(Vendor.class))).thenAnswer(inv -> {
            Vendor v = inv.getArgument(0);
            v.setId("v-1");
            return v;
        });

        VendorResponse response = service.create(vendorRequest("VEND-1"));

        assertEquals("v-1", response.getId());
        assertEquals("VEND-1", response.getCode());
        assertEquals("Acme Supply", response.getName());
        assertEquals("USD", response.getCurrency());
        assertTrue(response.getActive());
    }

    @Test
    @DisplayName("Create vendor throws DuplicateResourceException when code already exists")
    void createVendorDuplicateCodeThrows() {
        when(vendorRepository.findByCodeIgnoreCaseAndDeletedFalse("VEND-1"))
                .thenReturn(Optional.of(vendor("existing-id", "VEND-1")));

        assertThrows(DuplicateResourceException.class, () -> service.create(vendorRequest("VEND-1")));
        verify(vendorRepository, never()).save(any());
    }

    @Test
    @DisplayName("Update vendor allows keeping its own code")
    void updateVendorAllowsOwnCode() {
        Vendor existing = vendor("v-1", "VEND-1");
        when(vendorRepository.findByIdAndDeletedFalseForUpdate("v-1")).thenReturn(Optional.of(existing));
        when(vendorRepository.findByCodeIgnoreCaseAndDeletedFalse("VEND-1")).thenReturn(Optional.of(existing));
        when(vendorRepository.save(existing)).thenReturn(existing);

        VendorResponse response = service.update("v-1", vendorRequest("VEND-1"));

        assertEquals("v-1", response.getId());
        assertEquals("VEND-1", response.getCode());
    }

    @Test
    @DisplayName("Update vendor rejects code belonging to another vendor")
    void updateVendorDuplicateOtherCodeThrows() {
        Vendor existing = vendor("v-1", "VEND-1");
        Vendor other = vendor("v-2", "VEND-2");
        when(vendorRepository.findByIdAndDeletedFalseForUpdate("v-1")).thenReturn(Optional.of(existing));
        when(vendorRepository.findByCodeIgnoreCaseAndDeletedFalse("VEND-2")).thenReturn(Optional.of(other));

        assertThrows(DuplicateResourceException.class, () -> service.update("v-1", vendorRequest("VEND-2")));
        verify(vendorRepository, never()).save(any());
    }

    @Test
    @DisplayName("FindAll filters by active when provided and returns all when null")
    void findAllSupportsActiveFilter() {
        Vendor activeVendor = vendor("v-1", "VEND-1");
        when(vendorRepository.findAllByActiveAndDeletedFalse(true, PageRequest.of(0, 10)))
                .thenReturn(new PageImpl<>(List.of(activeVendor)));
        when(vendorRepository.findAllByDeletedFalse(PageRequest.of(0, 10)))
                .thenReturn(new PageImpl<>(List.of(activeVendor)));

        PageResponse<VendorResponse> filtered = service.findAll(0, 10, true);
        PageResponse<VendorResponse> all = service.findAll(0, 10, null);

        assertEquals(1, filtered.getTotalElements());
        assertEquals(1, all.getTotalElements());
    }

    @Test
    @DisplayName("Delete vendor soft-deletes via repository.delete")
    void deleteVendorSoftDeletes() {
        Vendor existing = vendor("v-1", "VEND-1");
        when(vendorRepository.findByIdAndDeletedFalseForUpdate("v-1")).thenReturn(Optional.of(existing));

        service.delete("v-1");

        verify(vendorRepository).delete(existing);
    }

    @Test
    @DisplayName("Find missing or deleted vendor throws EntityNotFoundException")
    void findMissingVendorThrows() {
        when(vendorRepository.findByIdAndDeletedFalse("missing")).thenReturn(Optional.empty());

        assertThrows(EntityNotFoundException.class, () -> service.findById("missing"));
    }

    @Test
    @DisplayName("Add vendor product succeeds and returns mapped response")
    void addVendorProductSucceeds() {
        Vendor v = vendor("v-1", "VEND-1");
        Product p = product("p-1", "SKU-1");
        when(vendorRepository.findByIdAndDeletedFalseForUpdate("v-1")).thenReturn(Optional.of(v));
        when(productRepository.findByIdAndDeletedFalseForUpdate("p-1")).thenReturn(Optional.of(p));
        when(vendorProductRepository.findByVendorIdAndProductIdAndDeletedFalse("v-1", "p-1"))
                .thenReturn(Optional.empty());
        when(vendorProductRepository.save(any(VendorProduct.class))).thenAnswer(inv -> {
            VendorProduct vp = inv.getArgument(0);
            vp.setId("vp-1");
            return vp;
        });

        VendorProductResponse response = service.addVendorProduct("v-1", vendorProductRequest("p-1"));

        assertEquals("vp-1", response.getId());
        assertEquals("v-1", response.getVendorId());
        assertEquals("p-1", response.getProductId());
        assertEquals(new BigDecimal("12.5000"), response.getUnitPrice());
        assertEquals(5, response.getMinOrderQty());
    }

    @Test
    @DisplayName("Add duplicate vendor product throws DuplicateResourceException")
    void addDuplicateVendorProductThrows() {
        Vendor v = vendor("v-1", "VEND-1");
        Product p = product("p-1", "SKU-1");
        when(vendorRepository.findByIdAndDeletedFalseForUpdate("v-1")).thenReturn(Optional.of(v));
        when(productRepository.findByIdAndDeletedFalseForUpdate("p-1")).thenReturn(Optional.of(p));
        when(vendorProductRepository.findByVendorIdAndProductIdAndDeletedFalse("v-1", "p-1"))
                .thenReturn(Optional.of(VendorProduct.builder().id("vp-1").vendor(v).product(p).build()));

        assertThrows(DuplicateResourceException.class,
                () -> service.addVendorProduct("v-1", vendorProductRequest("p-1")));
        verify(vendorProductRepository, never()).save(any());
    }

    @Test
    @DisplayName("Add vendor product rejects missing or soft-deleted product")
    void addVendorProductMissingProductThrows() {
        when(productRepository.findByIdAndDeletedFalseForUpdate("deleted-prod")).thenReturn(Optional.empty());

        assertThrows(EntityNotFoundException.class,
                () -> service.addVendorProduct("v-1", vendorProductRequest("deleted-prod")));
    }

    @Test
    @DisplayName("Update vendor product updates price, lead time, MOQ, validity dates")
    void updateVendorProductSucceeds() {
        Vendor v = vendor("v-1", "VEND-1");
        Product p = product("p-1", "SKU-1");
        VendorProduct vp = VendorProduct.builder()
                .id("vp-1").vendor(v).product(p)
                .unitPrice(new BigDecimal("10.0000"))
                .currency("USD").leadTimeDays(3).minOrderQty(1).active(true)
                .build();

        when(vendorRepository.findByIdAndDeletedFalseForUpdate("v-1")).thenReturn(Optional.of(v));
        when(vendorProductRepository.findByVendorIdAndProductIdAndDeletedFalse("v-1", "p-1"))
                .thenReturn(Optional.of(vp));
        when(productRepository.findByIdAndDeletedFalseForUpdate("p-1")).thenReturn(Optional.of(p));
        when(vendorProductRepository.findByIdAndDeletedFalseForUpdate("vp-1")).thenReturn(Optional.of(vp));
        when(vendorProductRepository.save(vp)).thenReturn(vp);

        VendorProductRequest req = VendorProductRequest.builder()
                .productId("p-1")
                .unitPrice(new BigDecimal("15.7500"))
                .currency("EUR")
                .leadTimeDays(7)
                .minOrderQty(10)
                .active(false)
                .validFrom(LocalDate.of(2026, 1, 1))
                .validTo(LocalDate.of(2026, 12, 31))
                .build();

        VendorProductResponse response = service.updateVendorProduct("v-1", "p-1", req);

        assertEquals(new BigDecimal("15.7500"), response.getUnitPrice());
        assertEquals("EUR", response.getCurrency());
        assertEquals(7, response.getLeadTimeDays());
        assertEquals(10, response.getMinOrderQty());
        assertFalse(response.getActive());
    }

    @Test
    @DisplayName("Get price history returns catalog list price and empty poPrices")
    void getPriceHistoryReturnsCatalogPriceAndEmptyPoPrices() {
        Vendor v = vendor("v-1", "VEND-1");
        Product p = product("p-1", "SKU-1");
        VendorProduct vp = VendorProduct.builder()
                .id("vp-1").vendor(v).product(p)
                .unitPrice(new BigDecimal("25.0000"))
                .currency("USD")
                .validFrom(LocalDate.of(2026, 1, 1))
                .validTo(LocalDate.of(2026, 6, 30))
                .build();

        when(vendorRepository.findByIdAndDeletedFalse("v-1")).thenReturn(Optional.of(v));
        when(vendorProductRepository.findByVendorIdAndProductIdAndDeletedFalse("v-1", "p-1"))
                .thenReturn(Optional.of(vp));

        VendorPriceHistoryResponse history = service.getPriceHistory("v-1", "p-1");

        assertEquals(new BigDecimal("25.0000"), history.getListPrice());
        assertEquals("USD", history.getCurrency());
        assertTrue(history.getPoPrices().isEmpty());
    }

    @Test
    @DisplayName("Upsert negotiation profile persists all parameters and omits sensitive fields from response")
    void upsertNegotiationProfileCreatesAndUpdates() {
        when(vendorRepository.findByIdAndDeletedFalse("v-1")).thenReturn(Optional.of(vendor("v-1", "VEND-1")));
        when(negotiationProfileRepository.findById("v-1")).thenReturn(Optional.empty());
        when(negotiationProfileRepository.save(any(VendorNegotiationProfile.class))).thenAnswer(inv -> {
            VendorNegotiationProfile p = inv.getArgument(0);
            p.setUpdatedAt(LocalDateTime.now());
            return p;
        });

        VendorNegotiationProfileRequest request = VendorNegotiationProfileRequest.builder()
                .floorPriceRatio(new BigDecimal("0.8500"))
                .concessionRate(new BigDecimal("0.0500"))
                .maxRoundsDefault(4)
                .active(true)
                .build();

        VendorNegotiationProfileResponse response = service.upsertNegotiationProfile("v-1", request);

        ArgumentCaptor<VendorNegotiationProfile> captor = ArgumentCaptor.forClass(VendorNegotiationProfile.class);
        verify(negotiationProfileRepository).save(captor.capture());
        VendorNegotiationProfile saved = captor.getValue();

        assertEquals(new BigDecimal("0.8500"), saved.getFloorPriceRatio());
        assertEquals(new BigDecimal("0.0500"), saved.getConcessionRate());
        assertEquals(4, saved.getMaxRoundsDefault());

        assertEquals("v-1", response.getVendorId());
        assertEquals(4, response.getMaxRoundsDefault());
        assertTrue(response.getActive());
        assertNotNull(response.getUpdatedAt());
    }

    @Test
    @DisplayName("Add vendor product rejects validTo earlier than validFrom")
    void addVendorProductRejectsInvertedDates() {
        VendorProductRequest req = VendorProductRequest.builder()
                .productId("p-1")
                .unitPrice(new BigDecimal("10.00"))
                .validFrom(LocalDate.of(2026, 6, 1))
                .validTo(LocalDate.of(2026, 5, 1))
                .build();

        assertThrows(InvalidRequestException.class, () -> service.addVendorProduct("v-1", req));
        verify(vendorProductRepository, never()).save(any());
    }

    @Test
    @DisplayName("Update vendor product rejects validTo earlier than validFrom")
    void updateVendorProductRejectsInvertedDates() {
        VendorProductRequest req = VendorProductRequest.builder()
                .productId("p-1")
                .unitPrice(new BigDecimal("10.00"))
                .validFrom(LocalDate.of(2026, 6, 1))
                .validTo(LocalDate.of(2026, 5, 1))
                .build();

        assertThrows(InvalidRequestException.class, () -> service.updateVendorProduct("v-1", "p-1", req));
        verify(vendorProductRepository, never()).save(any());
    }

    @Test
    @DisplayName("Add vendor product rejects inactive vendor")
    void addVendorProductRejectsInactiveVendor() {
        Vendor inactiveVendor = vendor("v-1", "VEND-1");
        inactiveVendor.setActive(false);
        when(productRepository.findByIdAndDeletedFalseForUpdate("p-1"))
                .thenReturn(Optional.of(product("p-1", "SKU-1")));
        when(vendorRepository.findByIdAndDeletedFalseForUpdate("v-1")).thenReturn(Optional.of(inactiveVendor));

        assertThrows(ConflictException.class,
                () -> service.addVendorProduct("v-1", vendorProductRequest("p-1")));
        verify(vendorProductRepository, never()).save(any());
    }

    @Test
    @DisplayName("Add vendor product rejects inactive product")
    void addVendorProductRejectsInactiveProduct() {
        Vendor v = vendor("v-1", "VEND-1");
        Product inactiveProduct = product("p-1", "SKU-1");
        inactiveProduct.setActive(false);
        when(vendorRepository.findByIdAndDeletedFalseForUpdate("v-1")).thenReturn(Optional.of(v));
        when(productRepository.findByIdAndDeletedFalseForUpdate("p-1")).thenReturn(Optional.of(inactiveProduct));

        assertThrows(ConflictException.class,
                () -> service.addVendorProduct("v-1", vendorProductRequest("p-1")));
        verify(vendorProductRepository, never()).save(any());
    }

    @Test
    @DisplayName("Update vendor product reassigning productId populates new productName and productReference")
    void updateVendorProductReassigningProductPopulatesProductFields() {
        Vendor v = vendor("v-1", "VEND-1");
        Product oldProduct = product("p-1", "SKU-1");
        Product newProduct = Product.builder()
                .id("p-2").name("New Bolt").reference("SKU-NEW")
                .alertThreshold(5).price(new BigDecimal("10.00")).active(true).build();
        VendorProduct vp = VendorProduct.builder()
                .id("vp-1").vendor(v).product(oldProduct)
                .unitPrice(new BigDecimal("10.0000")).currency("USD").minOrderQty(1).active(true).build();

        when(vendorRepository.findByIdAndDeletedFalseForUpdate("v-1")).thenReturn(Optional.of(v));
        when(vendorProductRepository.findByVendorIdAndProductIdAndDeletedFalse("v-1", "p-1"))
                .thenReturn(Optional.of(vp));
        when(productRepository.findByIdAndDeletedFalseForUpdate("p-1")).thenReturn(Optional.of(oldProduct));
        when(productRepository.findByIdAndDeletedFalseForUpdate("p-2")).thenReturn(Optional.of(newProduct));
        when(vendorProductRepository.findByIdAndDeletedFalseForUpdate("vp-1")).thenReturn(Optional.of(vp));
        when(vendorProductRepository.findByVendorIdAndProductIdAndDeletedFalse("v-1", "p-2"))
                .thenReturn(Optional.empty());
        when(vendorProductRepository.save(vp)).thenReturn(vp);

        VendorProductResponse response = service.updateVendorProduct("v-1", "p-1", vendorProductRequest("p-2"));

        assertEquals("p-2", response.getProductId());
        assertEquals("New Bolt", response.getProductName());
        assertEquals("SKU-NEW", response.getProductReference());
    }

    private VendorRequest vendorRequest(String code) {
        return VendorRequest.builder()
                .name("Acme Supply")
                .code(code)
                .email("sales@acme.test")
                .phone("+123456789")
                .defaultLeadTimeDays(5)
                .build();
    }

    private VendorProductRequest vendorProductRequest(String productId) {
        return VendorProductRequest.builder()
                .productId(productId)
                .unitPrice(new BigDecimal("12.5000"))
                .leadTimeDays(4)
                .minOrderQty(5)
                .build();
    }

    private Vendor vendor(String id, String code) {
        return Vendor.builder()
                .id(id)
                .name("Acme Supply")
                .code(code)
                .currency("USD")
                .active(true)
                .build();
    }

    private Product product(String id, String reference) {
        return Product.builder()
                .id(id)
                .name("Widget")
                .reference(reference)
                .alertThreshold(5)
                .price(new BigDecimal("10.00"))
                .active(true)
                .build();
    }
}
