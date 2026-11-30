package ali.ragab.saas_multi_tennant_app.requests;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class VendorProductRequest {

    @NotBlank(message = "Product ID is required")
    private String productId;

    @NotNull(message = "Unit price is required")
    @Positive(message = "Unit price must be positive")
    private BigDecimal unitPrice;

    @Size(max = 3, message = "Currency code must be at most 3 characters")
    private String currency;

    @PositiveOrZero(message = "Lead time days must be zero or positive")
    private Integer leadTimeDays;

    @Positive(message = "Minimum order quantity must be at least 1")
    private Integer minOrderQty;

    private Boolean active;

    private LocalDate validFrom;

    private LocalDate validTo;

    @AssertTrue(message = "validTo must be on or after validFrom")
    public boolean isValidDateRange() {
        return validFrom == null || validTo == null || !validTo.isBefore(validFrom);
    }
}
