package ali.ragab.saas_multi_tennant_app.agents.forecast;

import java.util.List;

public interface ForecastingEngine {

    ForecastMethod method();

    double forecastDailyRate(List<Double> dailyDemand);

    String modelVersion();
}
