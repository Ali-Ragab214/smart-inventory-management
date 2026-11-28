package ali.ragab.saas_multi_tennant_app.responses;

import lombok.*;

import java.math.BigDecimal;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class LowStockItemResponse {
    private String productId;
    private String sku;
    private String name;
    private Integer onHand;
    private Integer reorderPoint;

    // Forecast fields — null until P5-T1 implements demand forecasting
    private BigDecimal daysOfCover;
    private BigDecimal forecastDailyRate;
    private BigDecimal trendPct;
    private Integer suggestedOrderQty;

    // P1-T2 compatibility fields
    private String productName;
    private String productReference;
    private Integer alertThreshold;
    private Integer shortfall;
}
