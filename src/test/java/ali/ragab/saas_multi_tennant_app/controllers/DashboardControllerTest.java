package ali.ragab.saas_multi_tennant_app.controllers;

import ali.ragab.saas_multi_tennant_app.exceptions.GlobalExceptionHandler;
import ali.ragab.saas_multi_tennant_app.responses.LowStockItemResponse;
import ali.ragab.saas_multi_tennant_app.services.DashboardService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class DashboardControllerTest {

    private DashboardService dashboardService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        dashboardService = mock(DashboardService.class);
        mockMvc = MockMvcBuilders
                .standaloneSetup(new DashboardController(dashboardService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    @DisplayName("GET /dashboard/low-stock returns 200 with low-stock items")
    void getLowStockReturnsOk() throws Exception {
        when(dashboardService.getLowStockItems(null)).thenReturn(List.of(
                LowStockItemResponse.builder()
                        .productId("prod-1")
                        .sku("SKU-118")
                        .name("Widget")
                        .onHand(3)
                        .reorderPoint(10)
                        .alertThreshold(10)
                        .shortfall(7)
                        .build()));

        mockMvc.perform(get("/api/v1/dashboard/low-stock"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].productId").value("prod-1"))
                .andExpect(jsonPath("$[0].sku").value("SKU-118"))
                .andExpect(jsonPath("$[0].name").value("Widget"))
                .andExpect(jsonPath("$[0].onHand").value(3))
                .andExpect(jsonPath("$[0].reorderPoint").value(10))
                .andExpect(jsonPath("$[0].shortfall").value(7))
                // Forecast fields are null
                .andExpect(jsonPath("$[0].daysOfCover").doesNotExist())
                .andExpect(jsonPath("$[0].forecastDailyRate").doesNotExist())
                .andExpect(jsonPath("$[0].trendPct").doesNotExist())
                .andExpect(jsonPath("$[0].suggestedOrderQty").doesNotExist());
    }

    @Test
    @DisplayName("GET /dashboard/low-stock?limit=1 returns at most 1 item")
    void getLowStockWithLimitReturnsLimited() throws Exception {
        when(dashboardService.getLowStockItems(1)).thenReturn(List.of(
                LowStockItemResponse.builder()
                        .productId("prod-1")
                        .sku("SKU-001")
                        .name("Most Critical")
                        .onHand(0)
                        .reorderPoint(10)
                        .build()));

        mockMvc.perform(get("/api/v1/dashboard/low-stock").param("limit", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    @DisplayName("GET /dashboard/low-stock returns empty list when no low-stock products")
    void noLowStockReturnsEmptyList() throws Exception {
        when(dashboardService.getLowStockItems(null)).thenReturn(List.of());

        mockMvc.perform(get("/api/v1/dashboard/low-stock"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }
}
