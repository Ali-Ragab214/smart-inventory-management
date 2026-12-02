package ali.ragab.saas_multi_tennant_app.mappers;

import ali.ragab.saas_multi_tennant_app.entities.PurchaseOrder;
import ali.ragab.saas_multi_tennant_app.entities.PurchaseOrderLine;
import ali.ragab.saas_multi_tennant_app.responses.PurchaseOrderLineResponse;
import ali.ragab.saas_multi_tennant_app.responses.PurchaseOrderResponse;
import ali.ragab.saas_multi_tennant_app.responses.PurchaseOrderSummaryResponse;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class PurchaseOrderMapper {

    public PurchaseOrderResponse toResponse(final PurchaseOrder po) {
        final List<PurchaseOrderLineResponse> lineResponses = po.getLines() == null
                ? List.of()
                : po.getLines().stream().map(this::toLineResponse).toList();

        return PurchaseOrderResponse.builder()
                .id(po.getId())
                .reference(po.getReference())
                .vendorId(po.getVendor() != null ? po.getVendor().getId() : null)
                .vendorName(po.getVendor() != null ? po.getVendor().getName() : null)
                .vendorCode(po.getVendor() != null ? po.getVendor().getCode() : null)
                .status(po.getStatus())
                .source(po.getSource())
                .currency(po.getCurrency())
                .subtotal(po.getSubtotal())
                .total(po.getTotal())
                .expectedDeliveryDate(po.getExpectedDeliveryDate())
                .notes(po.getNotes())
                .reasoning(po.getReasoning())
                .approvalId(po.getApprovalId())
                .negotiationId(po.getNegotiationId())
                .rejectionReason(po.getRejectionReason())
                .cancellationReason(po.getCancellationReason())
                .approvedBy(po.getApprovedBy())
                .approvedAt(po.getApprovedAt())
                .finalizedAt(po.getFinalizedAt())
                .version(po.getVersion())
                .createdAt(po.getCreatedAt())
                .updatedAt(po.getUpdatedAt())
                .createdBy(po.getCreatedBy())
                .lines(lineResponses)
                .build();
    }

    public PurchaseOrderSummaryResponse toSummaryResponse(final PurchaseOrder po) {
        return PurchaseOrderSummaryResponse.builder()
                .id(po.getId())
                .reference(po.getReference())
                .vendorId(po.getVendor() != null ? po.getVendor().getId() : null)
                .vendorName(po.getVendor() != null ? po.getVendor().getName() : null)
                .status(po.getStatus())
                .source(po.getSource())
                .currency(po.getCurrency())
                .total(po.getTotal())
                .expectedDeliveryDate(po.getExpectedDeliveryDate())
                .lineCount(po.getLines() != null ? po.getLines().size() : 0)
                .createdAt(po.getCreatedAt())
                .createdBy(po.getCreatedBy())
                .build();
    }

    public PurchaseOrderLineResponse toLineResponse(final PurchaseOrderLine line) {
        return PurchaseOrderLineResponse.builder()
                .id(line.getId())
                .productId(line.getProduct() != null ? line.getProduct().getId() : null)
                .productName(line.getProduct() != null ? line.getProduct().getName() : null)
                .productReference(line.getProduct() != null ? line.getProduct().getReference() : null)
                .quantity(line.getQuantity())
                .unitPrice(line.getUnitPrice())
                .lineTotal(line.getLineTotal())
                .receivedQuantity(line.getReceivedQuantity())
                .build();
    }
}
