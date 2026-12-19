package ali.ragab.saas_multi_tennant_app.services.impl;

import ali.ragab.saas_multi_tennant_app.common.PageResponse;
import ali.ragab.saas_multi_tennant_app.entities.Product;
import ali.ragab.saas_multi_tennant_app.entities.PurchaseOrderStatus;
import ali.ragab.saas_multi_tennant_app.entities.Vendor;
import ali.ragab.saas_multi_tennant_app.entities.VendorNegotiationProfile;
import ali.ragab.saas_multi_tennant_app.entities.VendorProduct;
import ali.ragab.saas_multi_tennant_app.config.TenantContext;
import ali.ragab.saas_multi_tennant_app.events.KnowledgeVendorCatalogChangedEvent;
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
import ali.ragab.saas_multi_tennant_app.services.VendorService;
import jakarta.persistence.EntityNotFoundException;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Transactional
@Slf4j
public class VendorServiceImpl implements VendorService {

    private final VendorRepository vendorRepository;
    private final VendorProductRepository vendorProductRepository;
    private final VendorNegotiationProfileRepository negotiationProfileRepository;
    private final ProductRepository productRepository;
    private final PurchaseOrderLineRepository purchaseOrderLineRepository;
    private final VendorMapper vendorMapper;
    private final VendorProductMapper vendorProductMapper;
    private final ApplicationEventPublisher eventPublisher;


    @Override
    public VendorResponse create(final VendorRequest request) {
        checkDuplicateVendorCode(request.getCode(), null);

        final Vendor entity = vendorMapper.toEntity(request);
        return vendorMapper.toResponse(vendorRepository.save(entity));
    }

    @Override
    public VendorResponse update(final String id, final VendorRequest request) {
        final Vendor vendor = vendorRepository.findByIdAndDeletedFalseForUpdate(id)
                .orElseThrow(() -> new EntityNotFoundException("Vendor does not exist"));
        checkDuplicateVendorCode(request.getCode(), id);

        vendor.setName(request.getName());
        vendor.setCode(request.getCode());
        vendor.setEmail(request.getEmail());
        vendor.setPhone(request.getPhone());
        vendor.setDefaultLeadTimeDays(request.getDefaultLeadTimeDays());
        if (request.getCurrency() != null && !request.getCurrency().isBlank()) {
            vendor.setCurrency(request.getCurrency());
        }
        if (request.getActive() != null) {
            vendor.setActive(request.getActive());
        }
        vendor.setNotes(request.getNotes());

        final Vendor saved = vendorRepository.save(vendor);
        publishCatalogChanged(saved.getId());
        return vendorMapper.toResponse(saved);
    }

    @Override
    public VendorResponse findById(final String id) {
        return vendorMapper.toResponse(findVendorOrThrow(id));
    }

    @Override
    public PageResponse<VendorResponse> findAll(final int page, final int size, final Boolean active) {
        final PageRequest pageRequest = PageRequest.of(page, size);
        final Page<Vendor> vendors = active != null
                ? vendorRepository.findAllByActiveAndDeletedFalse(active, pageRequest)
                : vendorRepository.findAllByDeletedFalse(pageRequest);
        final Page<VendorResponse> vendorResponses = vendors.map(vendorMapper::toResponse);
        return PageResponse.of(vendorResponses);
    }

    @Override
    public void delete(final String id) {
        final Vendor vendor = vendorRepository.findByIdAndDeletedFalseForUpdate(id)
                .orElseThrow(() -> new EntityNotFoundException("Vendor does not exist"));
        vendorRepository.delete(vendor); // soft-delete via @SQLDelete
        publishCatalogChanged(vendor.getId());
    }

    // ── Vendor Product Catalog

    @Override
    public List<VendorProductResponse> findVendorProducts(final String vendorId) {
        findVendorOrThrow(vendorId); // validate vendor exists
        return vendorProductRepository.findAllByVendorIdAndDeletedFalse(vendorId)
                .stream()
                .map(vendorProductMapper::toResponse)
                .toList();
    }

    @Override
    public VendorProductResponse addVendorProduct(final String vendorId, final VendorProductRequest request) {
        validateValidityDateRange(request);
        final Product product = productRepository.findByIdAndDeletedFalseForUpdate(request.getProductId())
                .orElseThrow(() -> new EntityNotFoundException("Product does not exist"));
        final Vendor vendor = vendorRepository.findByIdAndDeletedFalseForUpdate(vendorId)
                .orElseThrow(() -> new EntityNotFoundException("Vendor does not exist"));
        if (!Boolean.TRUE.equals(vendor.getActive())) {
            throw new ConflictException("Cannot add catalog entry to an inactive vendor");
        }
        if (!Boolean.TRUE.equals(product.getActive())) {
            throw new ConflictException("Cannot add an inactive product to the vendor catalog");
        }
        checkDuplicateVendorProduct(vendorId, request.getProductId());

        final VendorProduct vp = VendorProduct.builder()
                .vendor(vendor)
                .product(product)
                .unitPrice(request.getUnitPrice())
                .currency(request.getCurrency() == null || request.getCurrency().isBlank()
                        ? "USD"
                        : request.getCurrency())
                .leadTimeDays(request.getLeadTimeDays())
                .minOrderQty(request.getMinOrderQty() == null ? 1 : request.getMinOrderQty())
                .active(request.getActive() == null || request.getActive())
                .validFrom(request.getValidFrom())
                .validTo(request.getValidTo())
                .build();

        final VendorProduct saved = vendorProductRepository.save(vp);
        publishCatalogChanged(vendorId);
        return vendorProductMapper.toResponse(saved);
    }

    @Override
    public VendorProductResponse updateVendorProduct(final String vendorId, final String productId,
                                                      final VendorProductRequest request) {
        validateValidityDateRange(request);
        final VendorProduct initial = vendorProductRepository
                .findByVendorIdAndProductIdAndDeletedFalse(vendorId, productId)
                .orElseThrow(() -> new EntityNotFoundException(
                        "Catalog entry not found for vendor " + vendorId + " and product " + productId));
        final List<String> productIds = java.util.stream.Stream.of(initial.getProduct().getId(), request.getProductId())
                .distinct().sorted().toList();
        final List<Product> lockedProducts = new java.util.ArrayList<>();
        for (final String lockedProductId : productIds) {
            lockedProducts.add(productRepository.findByIdAndDeletedFalseForUpdate(lockedProductId)
                    .orElseThrow(() -> new EntityNotFoundException("Product does not exist")));
        }
        final Vendor vendor = vendorRepository.findByIdAndDeletedFalseForUpdate(vendorId)
                .orElseThrow(() -> new EntityNotFoundException("Vendor does not exist"));
        final VendorProduct vp = vendorProductRepository.findByIdAndDeletedFalseForUpdate(initial.getId())
                .orElseThrow(() -> new EntityNotFoundException("Catalog entry no longer exists"));
        if (!vp.getVendor().getId().equals(vendor.getId()) || !productIds.contains(vp.getProduct().getId())) {
            throw new ConflictException("Catalog entry changed while acquiring source locks");
        }

        // If the request changes the product, check for duplicate and active state
        if (!productId.equals(request.getProductId())) {
            final Product newProduct = lockedProducts.stream()
                    .filter(candidate -> candidate.getId().equals(request.getProductId())).findFirst()
                    .orElseThrow(() -> new EntityNotFoundException("Product does not exist"));
            if (!Boolean.TRUE.equals(newProduct.getActive())) {
                throw new ConflictException("Cannot assign an inactive product to the vendor catalog");
            }
            checkDuplicateVendorProduct(vendorId, request.getProductId());
            vp.setProduct(newProduct);
        }

        vp.setUnitPrice(request.getUnitPrice());
        if (request.getCurrency() != null && !request.getCurrency().isBlank()) {
            vp.setCurrency(request.getCurrency());
        }
        vp.setLeadTimeDays(request.getLeadTimeDays());
        if (request.getMinOrderQty() != null) {
            vp.setMinOrderQty(request.getMinOrderQty());
        }
        if (request.getActive() != null) {
            vp.setActive(request.getActive());
        }
        vp.setValidFrom(request.getValidFrom());
        vp.setValidTo(request.getValidTo());

        final VendorProduct saved = vendorProductRepository.save(vp);
        publishCatalogChanged(vendorId);
        return vendorProductMapper.toResponse(saved);
    }

    // ── Price History

    @Override
    public VendorPriceHistoryResponse getPriceHistory(final String vendorId, final String productId) {
        findVendorOrThrow(vendorId);
        final VendorProduct vp = vendorProductRepository
                .findByVendorIdAndProductIdAndDeletedFalse(vendorId, productId)
                .orElseThrow(() -> new EntityNotFoundException(
                        "Catalog entry not found for vendor " + vendorId + " and product " + productId));

        final List<VendorPriceHistoryResponse.PoPriceEntry> poPrices = purchaseOrderLineRepository
                .findPriceHistory(vendorId, productId,
                        List.of(PurchaseOrderStatus.APPROVED, PurchaseOrderStatus.FINALIZED))
                .stream()
                .map(line -> VendorPriceHistoryResponse.PoPriceEntry.builder()
                        .paidPrice(line.getUnitPrice())
                        .currency(line.getPurchaseOrder().getCurrency())
                        .poDate(line.getPurchaseOrder().getCreatedAt() != null
                                ? line.getPurchaseOrder().getCreatedAt().toLocalDate()
                                : null)
                        .poReference(line.getPurchaseOrder().getReference())
                        .build())
                .toList();

        final VendorPriceHistoryResponse response = vendorProductMapper.toPriceHistoryResponse(vp);
        response.setPoPrices(poPrices);
        return response;
    }

    // ── Negotiation Profile

    @Override
    public VendorNegotiationProfileResponse upsertNegotiationProfile(final String vendorId,
                                                                      final VendorNegotiationProfileRequest request) {
        findVendorOrThrow(vendorId);

        final VendorNegotiationProfile profile = negotiationProfileRepository.findById(vendorId)
                .map(existing -> {
                    existing.setFloorPriceRatio(request.getFloorPriceRatio());
                    existing.setConcessionRate(request.getConcessionRate());
                    existing.setMaxRoundsDefault(request.getMaxRoundsDefault());
                    if (request.getActive() != null) {
                        existing.setActive(request.getActive());
                    }
                    return existing;
                })
                .orElseGet(() -> VendorNegotiationProfile.builder()
                        .vendorId(vendorId)
                        .floorPriceRatio(request.getFloorPriceRatio())
                        .concessionRate(request.getConcessionRate())
                        .maxRoundsDefault(request.getMaxRoundsDefault())
                        .active(request.getActive() == null || request.getActive())
                        .build());

        final VendorNegotiationProfile saved = negotiationProfileRepository.save(profile);

        // Intentionally omit floorPriceRatio and concessionRate from response
        return VendorNegotiationProfileResponse.builder()
                .vendorId(saved.getVendorId())
                .maxRoundsDefault(saved.getMaxRoundsDefault())
                .active(saved.getActive())
                .updatedAt(saved.getUpdatedAt())
                .build();
    }

    // ── Private helpers

    private Vendor findVendorOrThrow(final String id) {
        return vendorRepository.findByIdAndDeletedFalse(id)
                .orElseThrow(() -> new EntityNotFoundException("Vendor does not exist"));
    }

    private Product findProductOrThrow(final String productId) {
        return productRepository.findByIdAndDeletedFalse(productId)
                .orElseThrow(() -> new EntityNotFoundException("Product does not exist"));
    }

    private void checkDuplicateVendorCode(final String code, final String excludedId) {
        final Optional<Vendor> existing = vendorRepository.findByCodeIgnoreCaseAndDeletedFalse(code);
        if (existing.isPresent() && (excludedId == null || !existing.get().getId().equals(excludedId))) {
            throw new DuplicateResourceException("Vendor with code " + code + " already exists");
        }
    }

    private void publishCatalogChanged(final String vendorId) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Vendor catalog events must be published inside a transaction");
        }
        eventPublisher.publishEvent(new KnowledgeVendorCatalogChangedEvent(TenantContext.requireTenant(), vendorId));
    }

    private void validateValidityDateRange(final VendorProductRequest request) {
        if (request.getValidFrom() != null && request.getValidTo() != null
                && request.getValidTo().isBefore(request.getValidFrom())) {
            throw new InvalidRequestException("validTo must be on or after validFrom");
        }
    }

    private void checkDuplicateVendorProduct(final String vendorId, final String productId) {
        vendorProductRepository.findByVendorIdAndProductIdAndDeletedFalse(vendorId, productId)
                .ifPresent(vp -> {
                    throw new DuplicateResourceException(
                            "Catalog entry already exists for vendor " + vendorId + " and product " + productId);
                });
    }
}
