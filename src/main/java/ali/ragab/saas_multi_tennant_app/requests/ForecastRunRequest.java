package ali.ragab.saas_multi_tennant_app.requests;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class ForecastRunRequest {

    private String productId;

    //window days is the number if past days to consider for the forecast, must be between 1 and 365
    @Min(value = 1, message = "windowDays must be at least 1")
    @Max(value = 365, message = "windowDays must not exceed 365")
    private Integer windowDays;

    //horizon days is the number of future days to forecast, must be between 1 and 180
    @Min(value = 1, message = "horizonDays must be at least 1")
    @Max(value = 180, message = "horizonDays must not exceed 180")
    private Integer horizonDays;
}
