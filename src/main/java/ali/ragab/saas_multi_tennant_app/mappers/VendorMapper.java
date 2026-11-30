package ali.ragab.saas_multi_tennant_app.mappers;

import ali.ragab.saas_multi_tennant_app.entities.Vendor;
import ali.ragab.saas_multi_tennant_app.requests.VendorRequest;
import ali.ragab.saas_multi_tennant_app.responses.VendorResponse;
import org.springframework.stereotype.Component;

@Component
public class VendorMapper {

    public Vendor toEntity(final VendorRequest request) {
        return Vendor.builder()
                .name(request.getName())
                .code(request.getCode())
                .email(request.getEmail())
                .phone(request.getPhone())
                .defaultLeadTimeDays(request.getDefaultLeadTimeDays())
                .currency(request.getCurrency() == null || request.getCurrency().isBlank()
                        ? "USD"
                        : request.getCurrency())
                .active(request.getActive() == null || request.getActive())
                .notes(request.getNotes())
                .build();
    }

    public VendorResponse toResponse(final Vendor vendor) {
        return VendorResponse.builder()
                .id(vendor.getId())
                .name(vendor.getName())
                .code(vendor.getCode())
                .email(vendor.getEmail())
                .phone(vendor.getPhone())
                .defaultLeadTimeDays(vendor.getDefaultLeadTimeDays())
                .currency(vendor.getCurrency())
                .active(vendor.getActive())
                .notes(vendor.getNotes())
                .createdAt(vendor.getCreatedAt())
                .updatedAt(vendor.getUpdatedAt())
                .build();
    }
}
