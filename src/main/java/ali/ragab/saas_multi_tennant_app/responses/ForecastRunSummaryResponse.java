package ali.ragab.saas_multi_tennant_app.responses;

import ali.ragab.saas_multi_tennant_app.agents.forecast.ForecastMethod;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class ForecastRunSummaryResponse {

    private String runId;
    private ForecastMethod method;
    private Integer windowDays;
    private int forecastsGenerated;
    private List<ForecastResponse> forecasts;
}
