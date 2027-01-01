package ali.ragab.saas_multi_tennant_app.controllers;

import ali.ragab.saas_multi_tennant_app.common.PageResponse;
import ali.ragab.saas_multi_tennant_app.requests.ForecastRunRequest;
import ali.ragab.saas_multi_tennant_app.responses.ForecastResponse;
import ali.ragab.saas_multi_tennant_app.responses.ForecastRunSummaryResponse;
import ali.ragab.saas_multi_tennant_app.services.DemandForecastService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/forecasts")
@RequiredArgsConstructor
@Tag(name = "Forecasts", description = "Demand forecasting agent runs, latest forecasts, and history")
public class ForecastController {

    private final DemandForecastService demandForecastService;

    @PostMapping("/run")
    @PreAuthorize("hasAnyRole('COMPANY_ADMIN','ADMINISTRATOR')")
    @Operation(summary = "Run demand forecasts on demand",
            description = "Runs the forecasting agent for all active SKUs or a single productId. Never creates an approval request or modifies stock.")
    public ResponseEntity<ForecastRunSummaryResponse> run(
            @Valid @RequestBody(required = false) final ForecastRunRequest request) {
        return ResponseEntity.ok(demandForecastService.runForecast(request));
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('COMPANY_ADMIN','ADMINISTRATOR','SALES_OPERATOR','USER')")
    @Operation(summary = "List demand forecasts",
            description = "Returns paginated forecasts for the active tenant, optionally filtered by productId and latest-per-product.")
    public ResponseEntity<PageResponse<ForecastResponse>> findAll(
            @RequestParam(name = "productId", required = false) final String productId,
            @RequestParam(name = "latest", defaultValue = "true") final boolean latest,
            @RequestParam(name = "page", defaultValue = "0") final int page,
            @RequestParam(name = "size", defaultValue = "10") final int size) {
        return ResponseEntity.ok(demandForecastService.findAll(productId, latest, page, size));
    }

    @GetMapping("/products/{id}/latest")
    @PreAuthorize("hasAnyRole('COMPANY_ADMIN','ADMINISTRATOR','SALES_OPERATOR','USER')")
    @Operation(summary = "Get the latest forecast for a product",
            description = "Returns the most recent demand forecast with confidence and plain-language explanation.")
    public ResponseEntity<ForecastResponse> findLatestByProduct(@PathVariable("id") final String id) {
        return ResponseEntity.ok(demandForecastService.findLatestByProductId(id));
    }

    @GetMapping("/products/{id}/history")
    @PreAuthorize("hasAnyRole('COMPANY_ADMIN','ADMINISTRATOR')")
    @Operation(summary = "Get forecast history for a product",
            description = "Returns past demand forecasts for a product ordered newest first.")
    public ResponseEntity<List<ForecastResponse>> findHistoryByProduct(
            @PathVariable("id") final String id,
            @RequestParam(name = "limit", required = false) final Integer limit) {
        return ResponseEntity.ok(demandForecastService.findHistoryByProductId(id, limit));
    }
}
