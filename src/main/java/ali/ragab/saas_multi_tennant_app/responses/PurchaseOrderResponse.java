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
import java.util.List;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class PurchaseOrderResponse {

    private String id;
    private String reference;
    private String vendorId;
    private String vendorName;
    private String vendorCode;
    private PurchaseOrderStatus status;
    private PurchaseOrderSource source;
    private String currency;
    private BigDecimal subtotal;
    private BigDecimal total;
    private LocalDate expectedDeliveryDate;
    private String notes;
    private String reasoning;
    private String approvalId;
    private String negotiationId;
    private String rejectionReason;
    private String cancellationReason;
    private String approvedBy;
    private LocalDateTime approvedAt;
    private LocalDateTime finalizedAt;
    private Long version;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private String createdBy;
    private List<PurchaseOrderLineResponse> lines;
}
