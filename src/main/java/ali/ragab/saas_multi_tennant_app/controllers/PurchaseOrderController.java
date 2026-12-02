package ali.ragab.saas_multi_tennant_app.controllers;

import ali.ragab.saas_multi_tennant_app.common.PageResponse;
import ali.ragab.saas_multi_tennant_app.entities.PurchaseOrderStatus;
import ali.ragab.saas_multi_tennant_app.requests.CancelPurchaseOrderRequest;
import ali.ragab.saas_multi_tennant_app.requests.NegotiatePurchaseOrderRequest;
import ali.ragab.saas_multi_tennant_app.requests.PurchaseOrderRequest;
import ali.ragab.saas_multi_tennant_app.responses.PurchaseOrderActionResponse;
import ali.ragab.saas_multi_tennant_app.responses.PurchaseOrderPriceHistoryResponse;
import ali.ragab.saas_multi_tennant_app.responses.PurchaseOrderResponse;
import ali.ragab.saas_multi_tennant_app.responses.PurchaseOrderSummaryResponse;
import ali.ragab.saas_multi_tennant_app.services.PurchaseOrderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/purchase-orders")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('COMPANY_ADMIN','ADMINISTRATOR')")
@Tag(name = "Purchase Orders", description = "Purchase order management and lifecycle API")
public class PurchaseOrderController {

    private final PurchaseOrderService purchaseOrderService;

    @GetMapping
    @Operation(summary = "List purchase orders", description = "Returns a paginated list of purchase orders, optionally filtered by status and vendorId")
    public ResponseEntity<PageResponse<PurchaseOrderSummaryResponse>> findAll(
            @RequestParam(name = "status", required = false) final PurchaseOrderStatus status,
            @RequestParam(name = "vendorId", required = false) final String vendorId,
            @RequestParam(name = "page", defaultValue = "0") final int page,
            @RequestParam(name = "size", defaultValue = "10") final int size
    ) {
        return ResponseEntity.ok(purchaseOrderService.findAll(status, vendorId, page, size));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get purchase order by ID")
    public ResponseEntity<PurchaseOrderResponse> findById(
            @PathVariable("id") final String id
    ) {
        return ResponseEntity.ok(purchaseOrderService.findById(id));
    }

    @PostMapping
    @Operation(summary = "Create a draft purchase order")
    public ResponseEntity<PurchaseOrderResponse> create(
            @Valid @RequestBody final PurchaseOrderRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(purchaseOrderService.create(request));
    }

    @PostMapping("/{id}/submit-for-approval")
    @Operation(summary = "Submit a draft purchase order for approval")
    public ResponseEntity<PurchaseOrderActionResponse> submitForApproval(
            @PathVariable("id") final String id
    ) {
        return ResponseEntity.ok(purchaseOrderService.submitForApproval(id));
    }

    @PostMapping("/{id}/negotiate")
    @Operation(summary = "Start vendor negotiation for a draft purchase order")
    public ResponseEntity<PurchaseOrderActionResponse> negotiate(
            @PathVariable("id") final String id,
            @Valid @RequestBody final NegotiatePurchaseOrderRequest request
    ) {
        return ResponseEntity.ok(purchaseOrderService.startNegotiation(id, request));
    }

    @PostMapping("/{id}/finalize")
    @Operation(summary = "Finalize an approved purchase order")
    public ResponseEntity<PurchaseOrderResponse> finalizeOrder(
            @PathVariable("id") final String id
    ) {
        return ResponseEntity.ok(purchaseOrderService.finalize(id));
    }

    @PostMapping("/{id}/cancel")
    @Operation(summary = "Cancel a purchase order")
    public ResponseEntity<PurchaseOrderResponse> cancel(
            @PathVariable("id") final String id,
            @Valid @RequestBody final CancelPurchaseOrderRequest request
    ) {
        return ResponseEntity.ok(purchaseOrderService.cancel(id, request.getReason()));
    }

    @GetMapping("/{id}/price-history")
    @Operation(summary = "Get price history for purchase order lines and vendor")
    public ResponseEntity<PurchaseOrderPriceHistoryResponse> getPriceHistory(
            @PathVariable("id") final String id
    ) {
        return ResponseEntity.ok(purchaseOrderService.getPriceHistory(id));
    }
}
