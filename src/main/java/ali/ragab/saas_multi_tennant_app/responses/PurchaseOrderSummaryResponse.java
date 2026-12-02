package ali.ragab.saas_multi_tennant_app.responses;

import ali.ragab.saas_multi_tennant_app.entities.PurchaseOrderSource;
import ali.ragab.saas_multi_tennant_app.entities.PurchaseOrderStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class PurchaseOrderSummaryResponse {

    private String id;
    private String reference;
    private String vendorId;
    private String vendorName;
    private PurchaseOrderStatus status;
    private PurchaseOrderSource source;
    private String currency;
    private BigDecimal total;
    private LocalDate expectedDeliveryDate;
    private int lineCount;
    private LocalDateTime createdAt;
    private String createdBy;
}
