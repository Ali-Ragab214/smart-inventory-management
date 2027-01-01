package ali.ragab.saas_multi_tennant_app.agents.forecast;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * Deterministic, documented confidence and trend calculations:
 *   - HIGH:   observedHistoryDays >= 21 and coefficientOfVariation <= 0.5
 *   - MEDIUM: observedHistoryDays >= 14 and coefficientOfVariation <= 0.8
 *   - LOW:    otherwise (including fewer than minHistoryDays or zero mean)
 *   - Trend:  (avg(last 7) - avg(previous 7)) / avg(previous 7) * 100, guarded against zero denominator.
 */
@Component
public class ConfidenceCalculator {

    public static final int HIGH_MIN_HISTORY_DAYS = 21;
    public static final double HIGH_MAX_CV = 0.5;
    public static final int MEDIUM_MIN_HISTORY_DAYS = 14;
    public static final double MEDIUM_MAX_CV = 0.8;

    public ForecastConfidence calculateConfidence(
            final List<Double> dailyDemand,
            final int observedHistoryDays,
            final int minHistoryDays) {
        if (dailyDemand == null || dailyDemand.isEmpty()) {
            return ForecastConfidence.LOW;
        }
        final int effectiveMin = Math.max(1, minHistoryDays);
        if (observedHistoryDays < effectiveMin || observedHistoryDays < MEDIUM_MIN_HISTORY_DAYS) {
            return ForecastConfidence.LOW;
        }

        final int sliceLength = Math.min(dailyDemand.size(), observedHistoryDays);
        final List<Double> observedSlice = dailyDemand.subList(dailyDemand.size() - sliceLength, dailyDemand.size());

        final double mean = mean(observedSlice);
        if (mean <= 0.0) {
            return ForecastConfidence.LOW;
        }
        final double stdDev = populationStdDev(observedSlice, mean);
        final double cv = stdDev / mean;

        if (observedHistoryDays >= HIGH_MIN_HISTORY_DAYS && cv <= HIGH_MAX_CV) {
            return ForecastConfidence.HIGH;
        }
        if (observedHistoryDays >= MEDIUM_MIN_HISTORY_DAYS && cv <= MEDIUM_MAX_CV) {
            return ForecastConfidence.MEDIUM;
        }
        return ForecastConfidence.LOW;
    }

    public BigDecimal calculateTrendPct(final List<Double> dailyDemand) {
        if (dailyDemand == null || dailyDemand.size() < 14) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        final int size = dailyDemand.size();
        final double last7Avg = mean(dailyDemand.subList(size - 7, size));
        final double prev7Avg = mean(dailyDemand.subList(size - 14, size - 7));
        if (prev7Avg <= 0.0) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        final double pct = ((last7Avg - prev7Avg) / prev7Avg) * 100.0;
        return BigDecimal.valueOf(pct).setScale(2, RoundingMode.HALF_UP);
    }

    private double mean(final List<Double> values) {
        double sum = 0.0;
        for (final Double v : values) {
            sum += v == null ? 0.0 : v;
        }
        return sum / values.size();
    }

    private double populationStdDev(final List<Double> values, final double mean) {
        double sqSum = 0.0;
        for (final Double v : values) {
            final double diff = (v == null ? 0.0 : v) - mean;
            sqSum += diff * diff;
        }
        return Math.sqrt(sqSum / values.size());
    }
}
