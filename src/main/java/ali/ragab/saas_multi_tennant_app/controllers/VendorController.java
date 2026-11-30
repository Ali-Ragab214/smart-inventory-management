package ali.ragab.saas_multi_tennant_app.controllers;

import ali.ragab.saas_multi_tennant_app.common.PageResponse;
import ali.ragab.saas_multi_tennant_app.requests.VendorNegotiationProfileRequest;
import ali.ragab.saas_multi_tennant_app.requests.VendorProductRequest;
import ali.ragab.saas_multi_tennant_app.requests.VendorRequest;
import ali.ragab.saas_multi_tennant_app.responses.VendorNegotiationProfileResponse;
import ali.ragab.saas_multi_tennant_app.responses.VendorPriceHistoryResponse;
import ali.ragab.saas_multi_tennant_app.responses.VendorProductResponse;
import ali.ragab.saas_multi_tennant_app.responses.VendorResponse;
import ali.ragab.saas_multi_tennant_app.services.VendorService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/vendors")
@RequiredArgsConstructor
@Tag(name = "Vendor", description = "Vendor management and catalog API")
public class VendorController {

    private final VendorService service;


    @GetMapping
    @PreAuthorize("hasAnyRole('COMPANY_ADMIN','ADMINISTRATOR','SALES_OPERATOR','USER')")
    @Operation(summary = "List vendors", description = "Returns a paginated list of vendors, optionally filtered by active status")
    public ResponseEntity<PageResponse<VendorResponse>> findAll(
            @RequestParam(name = "page", defaultValue = "0") final int page,
            @RequestParam(name = "size", defaultValue = "10") final int size,
            @RequestParam(name = "active", required = false) final Boolean active
    ) {
        return ResponseEntity.ok(service.findAll(page, size, active));
    }

    @GetMapping("/{vendor-id}")
    @PreAuthorize("hasAnyRole('COMPANY_ADMIN','ADMINISTRATOR','SALES_OPERATOR','USER')")
    @Operation(summary = "Get vendor by ID")
    public ResponseEntity<VendorResponse> findById(
            @PathVariable("vendor-id") final String vendorId
    ) {
        return ResponseEntity.ok(service.findById(vendorId));
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('COMPANY_ADMIN','ADMINISTRATOR')")
    @Operation(summary = "Create a new vendor")
    public ResponseEntity<VendorResponse> create(
            @Valid @RequestBody final VendorRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(request));
    }

    @PutMapping("/{vendor-id}")
    @PreAuthorize("hasAnyRole('COMPANY_ADMIN','ADMINISTRATOR')")
    @Operation(summary = "Update an existing vendor")
    public ResponseEntity<VendorResponse> update(
            @PathVariable("vendor-id") final String vendorId,
            @Valid @RequestBody final VendorRequest request
    ) {
        return ResponseEntity.ok(service.update(vendorId, request));
    }

    @DeleteMapping("/{vendor-id}")
    @PreAuthorize("hasAnyRole('COMPANY_ADMIN','ADMINISTRATOR')")
    @Operation(summary = "Soft-delete a vendor")
    public ResponseEntity<Void> delete(
            @PathVariable("vendor-id") final String vendorId
    ) {
        service.delete(vendorId);
        return ResponseEntity.noContent().build();
    }

    // ── Vendor Product Catalog ──────────────────────────────────────

    @GetMapping("/{vendor-id}/products")
    @PreAuthorize("hasAnyRole('COMPANY_ADMIN','ADMINISTRATOR','SALES_OPERATOR','USER')")
    @Operation(summary = "List catalog products for a vendor")
    public ResponseEntity<List<VendorProductResponse>> findVendorProducts(
            @PathVariable("vendor-id") final String vendorId
    ) {
        return ResponseEntity.ok(service.findVendorProducts(vendorId));
    }

    @PostMapping("/{vendor-id}/products")
    @PreAuthorize("hasAnyRole('COMPANY_ADMIN','ADMINISTRATOR')")
    @Operation(summary = "Add a product to the vendor catalog")
    public ResponseEntity<VendorProductResponse> addVendorProduct(
            @PathVariable("vendor-id") final String vendorId,
            @Valid @RequestBody final VendorProductRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.addVendorProduct(vendorId, request));
    }

    @PutMapping("/{vendor-id}/products/{product-id}")
    @PreAuthorize("hasAnyRole('COMPANY_ADMIN','ADMINISTRATOR')")
    @Operation(summary = "Update a vendor catalog entry")
    public ResponseEntity<VendorProductResponse> updateVendorProduct(
            @PathVariable("vendor-id") final String vendorId,
            @PathVariable("product-id") final String productId,
            @Valid @RequestBody final VendorProductRequest request
    ) {
        return ResponseEntity.ok(service.updateVendorProduct(vendorId, productId, request));
    }

    // ── Price History

    @GetMapping("/{vendor-id}/products/{product-id}/price-history")
    @PreAuthorize("hasAnyRole('COMPANY_ADMIN','ADMINISTRATOR')")
    @Operation(summary = "Get price history for a vendor-product pair",
            description = "Returns the catalog list price and PO-based paid prices (empty until P2-T2)")
    public ResponseEntity<VendorPriceHistoryResponse> getPriceHistory(
            @PathVariable("vendor-id") final String vendorId,
            @PathVariable("product-id") final String productId
    ) {
        return ResponseEntity.ok(service.getPriceHistory(vendorId, productId));
    }

    // ── Negotiation Profile

    @PutMapping("/{vendor-id}/negotiation-profile")
    @PreAuthorize("hasAnyRole('COMPANY_ADMIN','ADMINISTRATOR')")
    @Operation(summary = "Create or update the vendor negotiation profile",
            description = "Upserts simulation parameters. Response omits floorPriceRatio and concessionRate for security.")
    public ResponseEntity<VendorNegotiationProfileResponse> upsertNegotiationProfile(
            @PathVariable("vendor-id") final String vendorId,
            @Valid @RequestBody final VendorNegotiationProfileRequest request
    ) {
        return ResponseEntity.ok(service.upsertNegotiationProfile(vendorId, request));
    }
}
