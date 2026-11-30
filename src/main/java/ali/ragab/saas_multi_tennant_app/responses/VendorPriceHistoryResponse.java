package ali.ragab.saas_multi_tennant_app.responses;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class VendorPriceHistoryResponse {

    private BigDecimal listPrice;
    private String currency;
    private LocalDate validFrom;
    private LocalDate validTo;

    @Builder.Default
    private List<PoPriceEntry> poPrices = List.of();

    /**
     * Placeholder for PO-line prices. Will be populated by P2-T2.
     */
    @Getter
    @Setter
    @AllArgsConstructor
    @NoArgsConstructor
    @Builder
    public static class PoPriceEntry {
        private BigDecimal paidPrice;
        private String currency;
        private LocalDate poDate;
        private String poReference;
    }
}
