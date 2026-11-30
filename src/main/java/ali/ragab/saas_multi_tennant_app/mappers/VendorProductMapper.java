package ali.ragab.saas_multi_tennant_app.mappers;

import ali.ragab.saas_multi_tennant_app.entities.VendorProduct;
import ali.ragab.saas_multi_tennant_app.responses.VendorPriceHistoryResponse;
import ali.ragab.saas_multi_tennant_app.responses.VendorProductResponse;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class VendorProductMapper {

    public VendorProductResponse toResponse(final VendorProduct vp) {
        return VendorProductResponse.builder()
                .id(vp.getId())
                .vendorId(vp.getVendor().getId())
                .vendorName(vp.getVendor().getName())
                .productId(vp.getProduct().getId())
                .productName(vp.getProduct().getName())
                .productReference(vp.getProduct().getReference())
                .unitPrice(vp.getUnitPrice())
                .currency(vp.getCurrency())
                .leadTimeDays(vp.getLeadTimeDays())
                .minOrderQty(vp.getMinOrderQty())
                .active(vp.getActive())
                .validFrom(vp.getValidFrom())
                .validTo(vp.getValidTo())
                .createdAt(vp.getCreatedAt())
                .updatedAt(vp.getUpdatedAt())
                .build();
    }

    public VendorPriceHistoryResponse toPriceHistoryResponse(final VendorProduct vp) {
        return VendorPriceHistoryResponse.builder()
                .listPrice(vp.getUnitPrice())
                .currency(vp.getCurrency())
                .validFrom(vp.getValidFrom())
                .validTo(vp.getValidTo())
                .poPrices(List.of()) // Empty until P2-T2 adds PO entities
                .build();
    }
}
