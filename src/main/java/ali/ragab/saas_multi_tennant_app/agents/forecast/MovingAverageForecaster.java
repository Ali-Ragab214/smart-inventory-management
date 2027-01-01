package ali.ragab.saas_multi_tennant_app.agents.forecast;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Simple Moving Average over the supplied zero-filled daily demand window.
 */
@Component
public class MovingAverageForecaster implements ForecastingEngine {

    public static final String MODEL_VERSION = "moving-average-v1";

    @Override
    public ForecastMethod method() {
        return ForecastMethod.MOVING_AVERAGE;
    }

    @Override
    public double forecastDailyRate(final List<Double> dailyDemand) {
        if (dailyDemand == null || dailyDemand.isEmpty()) {
            return 0.0;
        }
        double sum = 0.0;
        for (final Double value : dailyDemand) {
            sum += value == null ? 0.0 : value;
        }
        return Math.max(0.0, sum / dailyDemand.size());
    }

    @Override
    public String modelVersion() {
        return MODEL_VERSION;
    }
}
