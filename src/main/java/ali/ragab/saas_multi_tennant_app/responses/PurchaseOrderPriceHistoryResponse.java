package ali.ragab.saas_multi_tennant_app.responses;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.util.List;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class PurchaseOrderPriceHistoryResponse {

    private String purchaseOrderId;
    private String reference;
    private String vendorId;
    private String vendorName;
    private String currency;
    private List<LinePriceHistory> lines;

    @Getter
    @Setter
    @AllArgsConstructor
    @NoArgsConstructor
    @Builder
    public static class LinePriceHistory {
        private String productId;
        private String productName;
        private String productReference;
        private BigDecimal orderedUnitPrice;
        private BigDecimal catalogListPrice;
        private List<VendorPriceHistoryResponse.PoPriceEntry> historicalPoPrices;
    }
}
