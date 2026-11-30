package ali.ragab.saas_multi_tennant_app.requests;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class VendorRequest {

    @NotBlank(message = "Vendor name is required")
    @Size(min = 2, max = 255, message = "Vendor name must be between 2 and 255 characters")
    private String name;

    @NotBlank(message = "Vendor code is required")
    @Size(min = 2, max = 50, message = "Vendor code must be between 2 and 50 characters")
    private String code;

    @Size(max = 255, message = "Email must not exceed 255 characters")
    private String email;

    @Size(max = 50, message = "Phone must not exceed 50 characters")
    private String phone;

    @PositiveOrZero(message = "Default lead time days must be zero or positive")
    private Integer defaultLeadTimeDays;

    @Size(max = 3, message = "Currency code must be at most 3 characters")
    private String currency;

    private Boolean active;

    private String notes;
}
