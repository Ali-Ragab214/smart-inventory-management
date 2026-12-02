package ali.ragab.saas_multi_tennant_app.requests;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;
import java.util.List;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class PurchaseOrderRequest {

    @NotBlank(message = "Vendor ID is required")
    private String vendorId;

    @Size(min = 3, max = 3, message = "Currency must be a 3-letter ISO code")
    private String currency;

    private LocalDate expectedDeliveryDate;

    private String notes;

    private String reasoning;

    @NotEmpty(message = "At least one purchase order line is required")
    @Valid
    private List<PurchaseOrderLineRequest> lines;
}
