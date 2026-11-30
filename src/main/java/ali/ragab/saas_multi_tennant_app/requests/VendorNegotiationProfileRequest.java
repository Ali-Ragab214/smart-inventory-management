package ali.ragab.saas_multi_tennant_app.requests;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Positive;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class VendorNegotiationProfileRequest {

    @DecimalMin(value = "0.0000", message = "Floor price ratio must be >= 0")
    @DecimalMax(value = "1.0000", message = "Floor price ratio must be <= 1")
    private BigDecimal floorPriceRatio;

    @DecimalMin(value = "0.0000", message = "Concession rate must be >= 0")
    @DecimalMax(value = "1.0000", message = "Concession rate must be <= 1")
    private BigDecimal concessionRate;

    @Positive(message = "Max rounds must be at least 1")
    private Integer maxRoundsDefault;

    private Boolean active;
}
