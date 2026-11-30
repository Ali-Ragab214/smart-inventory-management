package ali.ragab.saas_multi_tennant_app.responses;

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
public class VendorProductResponse {

    private String id;
    private String vendorId;
    private String vendorName;
    private String productId;
    private String productName;
    private String productReference;
    private BigDecimal unitPrice;
    private String currency;
    private Integer leadTimeDays;
    private Integer minOrderQty;
    private Boolean active;
    private LocalDate validFrom;
    private LocalDate validTo;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
