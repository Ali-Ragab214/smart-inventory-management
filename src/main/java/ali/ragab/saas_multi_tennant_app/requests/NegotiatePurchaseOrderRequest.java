package ali.ragab.saas_multi_tennant_app.requests;

import jakarta.validation.constraints.NotNull;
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
public class NegotiatePurchaseOrderRequest {

    @NotNull(message = "Target unit price is required")
    @Positive(message = "Target unit price must be positive")
    private BigDecimal targetUnitPrice;

    @NotNull(message = "Walk-away unit price is required")
    @Positive(message = "Walk-away unit price must be positive")
    private BigDecimal walkAwayUnitPrice;

    @NotNull(message = "Max rounds is required")
    @Positive(message = "Max rounds must be positive")
    private Integer maxRounds;
}
