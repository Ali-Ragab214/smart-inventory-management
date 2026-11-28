package ali.ragab.saas_multi_tennant_app.controllers;

import ali.ragab.saas_multi_tennant_app.responses.LowStockItemResponse;
import ali.ragab.saas_multi_tennant_app.services.DashboardService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/dashboard")
@RequiredArgsConstructor
@Tag(name = "Dashboard", description = "Dashboard views for managers — low-stock, aggregate KPIs (future)")
public class DashboardController {

    private final DashboardService dashboardService;

    @GetMapping("/low-stock")
    @PreAuthorize("hasAnyAuthority('ROLE_COMPANY_ADMIN','ROLE_ADMINISTRATOR')")
    @Operation(summary = "Low-stock dashboard",
            description = "Returns products at or below their reorder threshold, sorted by severity " +
                    "(on_hand / threshold ratio). Products without a balance row are treated as on_hand = 0. " +
                    "Forecast fields (daysOfCover, forecastDailyRate, trendPct, suggestedOrderQty) are null " +
                    "until P5-T1 implements demand forecasting.")
    public ResponseEntity<List<LowStockItemResponse>> getLowStock(
            @RequestParam(value = "limit", required = false) final Integer limit) {
        return ResponseEntity.ok(this.dashboardService.getLowStockItems(limit));
    }
}
