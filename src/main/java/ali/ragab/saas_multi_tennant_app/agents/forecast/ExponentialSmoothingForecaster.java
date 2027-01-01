package ali.ragab.saas_multi_tennant_app.agents.forecast;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Single Exponential Smoothing (SES):
 *   level_0 = y_0 (first observation in the zero-filled series)
 *   level_t = alpha * y_t + (1 - alpha) * level_{t-1}
 * Forecast daily rate equals the final smoothed level.
 */
@Component
public class ExponentialSmoothingForecaster implements ForecastingEngine {

    public static final double DEFAULT_ALPHA = 0.3;

    private final double alpha;

    public ExponentialSmoothingForecaster(
            @Value("${app.forecast.alpha:0.3}") final double alpha) {
        if (alpha <= 0.0 || alpha > 1.0) {
            throw new IllegalArgumentException("SES alpha must be in (0.0, 1.0]");
        }
        this.alpha = alpha;
    }

    @Override
    public ForecastMethod method() {
        return ForecastMethod.SES;
    }

    @Override
    public double forecastDailyRate(final List<Double> dailyDemand) {
        if (dailyDemand == null || dailyDemand.isEmpty()) {
            return 0.0;
        }
        double level = safe(dailyDemand.getFirst());
        for (int i = 1; i < dailyDemand.size(); i++) {
            final double observation = safe(dailyDemand.get(i));
            level = (alpha * observation) + ((1.0 - alpha) * level);
        }
        return Math.max(0.0, level);
    }

    public double alpha() {
        return alpha;
    }

    @Override
    public String modelVersion() {
        return "ses-v1-alpha-" + alpha;
    }

    private double safe(final Double value) {
        return value == null ? 0.0 : value;
    }
}
