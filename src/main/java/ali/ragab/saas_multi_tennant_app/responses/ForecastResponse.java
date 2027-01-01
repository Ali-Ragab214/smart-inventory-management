package ali.ragab.saas_multi_tennant_app.responses;

import ali.ragab.saas_multi_tennant_app.agents.forecast.ExplanationSource;
import ali.ragab.saas_multi_tennant_app.agents.forecast.ForecastConfidence;
import ali.ragab.saas_multi_tennant_app.agents.forecast.ForecastMethod;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class ForecastResponse {

    private String id;
    private String productId;
    private String sku;
    private String productName;
    private LocalDateTime generatedAt;
    private ForecastMethod method;
    private Integer windowDays;
    private Integer horizonDays;
    private BigDecimal dailyRate;
    private BigDecimal predictedDemand;
    private ForecastConfidence confidence;
    private BigDecimal trendPct;
    private String explanation;
    private ExplanationSource explanationSource;
    private String modelVersion;
    private String runId;
}
