package ali.ragab.saas_multi_tennant_app.requests;

import jakarta.validation.constraints.NotBlank;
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
public class CancelPurchaseOrderRequest {

    @NotBlank(message = "Cancellation reason is required")
    private String reason;
}
