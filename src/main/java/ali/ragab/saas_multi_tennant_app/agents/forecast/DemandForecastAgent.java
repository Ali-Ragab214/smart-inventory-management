package ali.ragab.saas_multi_tennant_app.agents.forecast;

import ali.ragab.saas_multi_tennant_app.agents.common.AgentRunContext;
import ali.ragab.saas_multi_tennant_app.agents.common.AgentType;
import ali.ragab.saas_multi_tennant_app.entities.DemandForecast;
import ali.ragab.saas_multi_tennant_app.entities.Product;
import ali.ragab.saas_multi_tennant_app.entities.VendorProduct;
import ali.ragab.saas_multi_tennant_app.repositories.DemandForecastRepository;
import ali.ragab.saas_multi_tennant_app.repositories.ProductRepository;
import ali.ragab.saas_multi_tennant_app.repositories.VendorProductRepository;
import ali.ragab.saas_multi_tennant_app.services.AgentRunService;
import jakarta.persistence.EntityNotFoundException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Autonomous, read-only demand forecasting agent.
 * Produces DemandForecast records and AgentRun/AgentRunLog audit entries.
 * Never creates ApprovalRequest, never mutates stock or purchase orders.
 */
@Component
@Slf4j
public class DemandForecastAgent {

    private static final int PRODUCT_BATCH_SIZE = 100;

    private final Map<ForecastMethod, ForecastingEngine> engines = new EnumMap<>(ForecastMethod.class);
    private final DemandSeriesBuilder demandSeriesBuilder;
    private final ConfidenceCalculator confidenceCalculator;
    private final ForecastExplanationService explanationService;
    private final ProductRepository productRepository;
    private final VendorProductRepository vendorProductRepository;
    private final DemandForecastRepository demandForecastRepository;
    private final AgentRunService agentRunService;
    private final TransactionTemplate requiresNewTransactions;

    private final ForecastMethod defaultMethod;
    private final int defaultWindowDays;
    private final int minHistoryDays;
    private final int defaultLeadTimeDays;
    private final int reviewPeriodDays;

    public DemandForecastAgent(
            final List<ForecastingEngine> engineList,
            final DemandSeriesBuilder demandSeriesBuilder,
            final ConfidenceCalculator confidenceCalculator,
            final ForecastExplanationService explanationService,
            final ProductRepository productRepository,
            final VendorProductRepository vendorProductRepository,
            final DemandForecastRepository demandForecastRepository,
            final AgentRunService agentRunService,
            final PlatformTransactionManager transactionManager,
            @Value("${app.forecast.method:SES}") final ForecastMethod defaultMethod,
            @Value("${app.forecast.window-days:28}") final int defaultWindowDays,
            @Value("${app.forecast.min-history-days:14}") final int minHistoryDays,
            @Value("${app.forecast.default-lead-time-days:7}") final int defaultLeadTimeDays,
            @Value("${app.forecast.review-period-days:7}") final int reviewPeriodDays) {
        for (final ForecastingEngine engine : engineList) {
            engines.put(engine.method(), engine);
        }
        this.demandSeriesBuilder = demandSeriesBuilder;
        this.confidenceCalculator = confidenceCalculator;
        this.explanationService = explanationService;
        this.productRepository = productRepository;
        this.vendorProductRepository = vendorProductRepository;
        this.demandForecastRepository = demandForecastRepository;
        this.agentRunService = agentRunService;
        this.requiresNewTransactions = new TransactionTemplate(transactionManager);
        this.requiresNewTransactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.defaultMethod = defaultMethod;
        this.defaultWindowDays = defaultWindowDays;
        this.minHistoryDays = minHistoryDays;
        this.defaultLeadTimeDays = defaultLeadTimeDays;
        this.reviewPeriodDays = reviewPeriodDays;
    }

    public RunOutcome runForecast(
            final String productId,
            final Integer windowDaysOverride,
            final Integer horizonDaysOverride,
            final String trigger) {
        final int windowDays = windowDaysOverride != null ? windowDaysOverride : defaultWindowDays;
        final ForecastMethod method = defaultMethod;
        final ForecastingEngine engine = engines.get(method);
        if (engine == null) {
            throw new IllegalStateException("No ForecastingEngine registered for method " + method);
        }

        final AgentRunContext ctx = agentRunService.startRunContext(AgentType.FORECAST, trigger);
        try {
            final List<Product> targets = resolveTargets(productId);
            final LocalDate endDate = LocalDate.now();
            final List<DemandForecast> saved = new ArrayList<>();
            int failedCount = 0;
            int auditLogFailureCount = 0;

            for (final Product product : targets) {
                final DemandForecast forecast;
                try {
                    // Commit each SKU forecast BEFORE writing its COMPLETED AgentRunLog (REQUIRES_NEW)
                    // so a rollback never leaves an audit log referencing a non-existent forecastId.
                    forecast = requiresNewTransactions.execute(status -> {
                        final int horizonDays = horizonDaysOverride != null
                                ? horizonDaysOverride
                                : resolveHorizonDays(product.getId());
                        return computeAndSaveForecast(
                                ctx.getRunId(), product, engine, windowDays, horizonDays, endDate);
                    });
                } catch (final RuntimeException skuFailure) {
                    failedCount++;
                    log.warn("Demand forecast failed for SKU {} in run {}", product.getReference(), ctx.getRunId(), skuFailure);
                    agentRunService.logStep(
                            ctx,
                            "FORECAST_" + product.getReference(),
                            Map.of("productId", product.getId(), "sku", product.getReference()),
                            null,
                            "FAILED",
                            skuFailure.getMessage(),
                            null);
                    if (productId != null && !productId.isBlank()) {
                        throw skuFailure;
                    }
                    continue;
                }

                if (forecast != null) {
                    saved.add(forecast);
                    try {
                        logCompletedSkuStep(ctx, product, forecast);
                    } catch (final RuntimeException auditFailure) {
                        auditLogFailureCount++;
                        log.warn("Committed forecast {} for SKU {} in run {}, but failed to record COMPLETED audit step",
                                forecast.getId(), product.getReference(), ctx.getRunId(), auditFailure);
                    }
                }
            }

            if (failedCount > 0 && saved.isEmpty()) {
                agentRunService.failRun(ctx.getRunId(),
                        "All " + failedCount + " forecast(s) failed using " + method + " (window=" + windowDays + "d)");
            } else {
                final String summary = "Generated " + saved.size() + " forecast(s)"
                        + (failedCount > 0 ? " (" + failedCount + " failed)" : "")
                        + (auditLogFailureCount > 0 ? " (" + auditLogFailureCount + " audit log warning(s))" : "")
                        + " using " + method + " (window=" + windowDays + "d)";
                agentRunService.completeRun(ctx.getRunId(), summary);
            }
            return new RunOutcome(ctx.getRunId(), method, windowDays, saved);
        } catch (final RuntimeException ex) {
            agentRunService.failRun(ctx.getRunId(), ex.getMessage());
            throw ex;
        }
    }

    private DemandForecast computeAndSaveForecast(
            final String runId,
            final Product product,
            final ForecastingEngine engine,
            final int windowDays,
            final int horizonDays,
            final LocalDate endDate) {
        final DemandSeriesBuilder.DemandSeries series =
                demandSeriesBuilder.build(product.getId(), windowDays, endDate);

        final double rawRate = engine.forecastDailyRate(series.dailyValues());
        final BigDecimal dailyRate = BigDecimal.valueOf(rawRate).setScale(4, RoundingMode.HALF_UP);
        final BigDecimal predictedDemand = dailyRate
                .multiply(BigDecimal.valueOf(horizonDays))
                .setScale(2, RoundingMode.HALF_UP);
        final ForecastConfidence confidence = confidenceCalculator.calculateConfidence(
                series.dailyValues(), series.observedHistoryDays(), minHistoryDays);
        final BigDecimal trendPct = confidenceCalculator.calculateTrendPct(series.dailyValues());

        final ForecastResult result = new ForecastResult(
                engine.method(),
                windowDays,
                horizonDays,
                dailyRate,
                predictedDemand,
                confidence,
                trendPct,
                engine.modelVersion(),
                series.observedHistoryDays(),
                series.nonZeroSaleDays());

        final ForecastExplanationService.ExplanationResult explanation =
                explanationService.explain(product.getReference(), product.getName(), result, minHistoryDays);

        return demandForecastRepository.save(DemandForecast.builder()
                .product(product)
                .generatedAt(LocalDateTime.now())
                .method(result.method())
                .windowDays(result.windowDays())
                .horizonDays(result.horizonDays())
                .dailyRate(result.dailyRate())
                .predictedDemand(result.predictedDemand())
                .confidence(result.confidence())
                .trendPct(result.trendPct())
                .explanation(explanation.text())
                .explanationSource(explanation.source())
                .modelVersion(result.modelVersion())
                .runId(runId)
                .build());
    }

    private void logCompletedSkuStep(
            final AgentRunContext ctx,
            final Product product,
            final DemandForecast entity) {
        final Map<String, Object> input = new LinkedHashMap<>();
        input.put("productId", product.getId());
        input.put("sku", product.getReference());
        input.put("method", entity.getMethod().name());
        input.put("windowDays", entity.getWindowDays());
        input.put("horizonDays", entity.getHorizonDays());

        final Map<String, Object> output = new LinkedHashMap<>();
        output.put("forecastId", entity.getId());
        output.put("dailyRate", entity.getDailyRate());
        output.put("predictedDemand", entity.getPredictedDemand());
        output.put("confidence", entity.getConfidence().name());
        output.put("trendPct", entity.getTrendPct());
        output.put("explanationSource", entity.getExplanationSource().name());

        agentRunService.logStep(ctx, "FORECAST_" + product.getReference(), input, output, "COMPLETED", null, null);
    }

    private List<Product> resolveTargets(final String productId) {
        if (productId != null && !productId.isBlank()) {
            final Product product = productRepository.findByIdAndDeletedFalse(productId.trim())
                    .orElseThrow(() -> new EntityNotFoundException("Product not found: " + productId));
            return List.of(product);
        }

        final List<Product> allProducts = new ArrayList<>();
        String afterId = null;
        List<String> batchIds;
        do {
            batchIds = productRepository.findNonDeletedIdsAfter(afterId, PRODUCT_BATCH_SIZE);
            if (!batchIds.isEmpty()) {
                allProducts.addAll(productRepository.findAllById(batchIds));
                afterId = batchIds.getLast();
            }
        } while (batchIds.size() == PRODUCT_BATCH_SIZE);
        return allProducts;
    }

    private int resolveHorizonDays(final String productId) {
        final List<VendorProduct> sortedVendorProducts = vendorProductRepository.findActiveByProductId(productId)
                .stream()
                .sorted(Comparator.comparing(VendorProduct::getId, Comparator.nullsLast(String::compareTo)))
                .toList();

        // Deterministic fallback chain:
        // 1. First (by VendorProduct.id) active VendorProduct with a non-negative leadTimeDays.
        // 2. First (by VendorProduct.id) active VendorProduct whose Vendor has a non-negative defaultLeadTimeDays.
        // 3. Configured defaultLeadTimeDays.
        int leadTime = defaultLeadTimeDays;
        boolean resolved = false;
        for (final VendorProduct vp : sortedVendorProducts) {
            if (vp.getLeadTimeDays() != null && vp.getLeadTimeDays() >= 0) {
                leadTime = vp.getLeadTimeDays();
                resolved = true;
                break;
            }
        }
        if (!resolved) {
            for (final VendorProduct vp : sortedVendorProducts) {
                if (vp.getVendor() != null
                        && vp.getVendor().getDefaultLeadTimeDays() != null
                        && vp.getVendor().getDefaultLeadTimeDays() >= 0) {
                    leadTime = vp.getVendor().getDefaultLeadTimeDays();
                    break;
                }
            }
        }
        return Math.max(1, leadTime + reviewPeriodDays);
    }

    public record RunOutcome(
            String runId,
            ForecastMethod method,
            int windowDays,
            List<DemandForecast> forecasts
    ) {
    }
}
