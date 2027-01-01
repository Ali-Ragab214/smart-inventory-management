package ali.ragab.saas_multi_tennant_app.agents.forecast;

import java.math.BigDecimal;

public record ForecastResult(
        ForecastMethod method,
        int windowDays,
        int horizonDays,
        BigDecimal dailyRate,
        BigDecimal predictedDemand,
        ForecastConfidence confidence,
        BigDecimal trendPct,
        String modelVersion,
        int observedHistoryDays,
        int nonZeroSaleDays
) {
}
