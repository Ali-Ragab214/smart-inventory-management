package ali.ragab.saas_multi_tennant_app.controllers;

import ali.ragab.saas_multi_tennant_app.agents.forecast.ExplanationSource;
import ali.ragab.saas_multi_tennant_app.agents.forecast.ForecastConfidence;
import ali.ragab.saas_multi_tennant_app.agents.forecast.ForecastMethod;
import ali.ragab.saas_multi_tennant_app.common.PageResponse;
import ali.ragab.saas_multi_tennant_app.exceptions.GlobalExceptionHandler;
import ali.ragab.saas_multi_tennant_app.exceptions.ResourceNotFoundException;
import ali.ragab.saas_multi_tennant_app.responses.ForecastResponse;
import ali.ragab.saas_multi_tennant_app.responses.ForecastRunSummaryResponse;
import ali.ragab.saas_multi_tennant_app.services.DemandForecastService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = ForecastController.class)
@AutoConfigureMockMvc(addFilters = false)
@ContextConfiguration(classes = {ForecastController.class, GlobalExceptionHandler.class})
class ForecastControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private DemandForecastService demandForecastService;

    private ForecastResponse sampleResponse() {
        return ForecastResponse.builder()
                .id("fc-1")
                .productId("p-1")
                .sku("SKU-118")
                .productName("Steel Bolt M8")
                .method(ForecastMethod.SES)
                .windowDays(28)
                .horizonDays(14)
                .dailyRate(new BigDecimal("3.5000"))
                .predictedDemand(new BigDecimal("49.00"))
                .confidence(ForecastConfidence.HIGH)
                .trendPct(new BigDecimal("5.00"))
                .explanation("Steady demand")
                .explanationSource(ExplanationSource.TEMPLATE)
                .modelVersion("ses-v1-alpha-0.3")
                .runId("run-1")
                .build();
    }

    @Test
    @DisplayName("POST /api/v1/forecasts/run returns 400 when windowDays is invalid")
    void runValidationRejectsInvalidWindow() throws Exception {
        mockMvc.perform(post("/api/v1/forecasts/run")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"windowDays\":0}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    @DisplayName("POST /api/v1/forecasts/run returns run summary")
    void runReturnsSummary() throws Exception {
        when(demandForecastService.runForecast(any())).thenReturn(ForecastRunSummaryResponse.builder()
                .runId("run-1")
                .method(ForecastMethod.SES)
                .windowDays(28)
                .forecastsGenerated(1)
                .forecasts(List.of(sampleResponse()))
                .build());

        mockMvc.perform(post("/api/v1/forecasts/run")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":\"p-1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.runId").value("run-1"))
                .andExpect(jsonPath("$.forecastsGenerated").value(1))
                .andExpect(jsonPath("$.forecasts[0].sku").value("SKU-118"));
    }

    @Test
    @DisplayName("GET /api/v1/forecasts returns paginated list")
    void listReturnsPage() throws Exception {
        when(demandForecastService.findAll(null, true, 0, 10)).thenReturn(PageResponse.<ForecastResponse>builder()
                .content(List.of(sampleResponse())).page(0).size(10).totalElements(1).totalPages(1).build());

        mockMvc.perform(get("/api/v1/forecasts?latest=true&page=0&size=10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].confidence").value("HIGH"));
    }

    @Test
    @DisplayName("GET /api/v1/forecasts/products/{id}/latest returns 404 when no forecast exists")
    void latestReturns404WhenMissing() throws Exception {
        when(demandForecastService.findLatestByProductId("p-missing"))
                .thenThrow(new ResourceNotFoundException("No forecast found"));

        mockMvc.perform(get("/api/v1/forecasts/products/p-missing/latest"))
                .andExpect(status().isNotFound());
    }
}
