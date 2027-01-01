package ali.ragab.saas_multi_tennant_app.agents.forecast;

import ali.ragab.saas_multi_tennant_app.agents.common.DeterministicLlmGateway;
import ali.ragab.saas_multi_tennant_app.agents.common.LlmGateway;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

@Component
@RequiredArgsConstructor
@Slf4j
public class ForecastExplanationService {

    private static final String SYSTEM_PROMPT = """
            You are a demand forecasting assistant.
            Rewrite the provided forecast summary in 1-2 concise plain-language sentences.
            Never alter, round, or invent any number, SKU, date, method, or confidence label.
            Do not recommend creating purchase orders or modifying stock.
            """;

    private final LlmGateway llmGateway;

    @Value("${app.forecast.llm-explanation.enabled:false}")
    private boolean llmExplanationEnabled;

    public ExplanationResult explain(
            final String sku,
            final String productName,
            final ForecastResult result,
            final int minHistoryDays) {
        final String template = buildTemplate(sku, productName, result, minHistoryDays);
        if (!llmExplanationEnabled || DeterministicLlmGateway.MODEL_NAME.equals(llmGateway.modelName())) {
            return new ExplanationResult(template, ExplanationSource.TEMPLATE);
        }

        try {
            final String polished = llmGateway.complete(SYSTEM_PROMPT, template);
            if (polished == null || polished.isBlank()) {
                return new ExplanationResult(template, ExplanationSource.TEMPLATE);
            }
            return new ExplanationResult(polished.trim(), ExplanationSource.LLM);
        } catch (final RuntimeException ex) {
            log.warn("LLM forecast explanation failed for SKU {}; falling back to deterministic template", sku, ex);
            return new ExplanationResult(template, ExplanationSource.TEMPLATE);
        }
    }

    public String buildTemplate(
            final String sku,
            final String productName,
            final ForecastResult result,
            final int minHistoryDays) {
        final String label = productName != null && !productName.isBlank()
                ? sku + " (" + productName + ")"
                : sku;

        if (result.observedHistoryDays() < minHistoryDays || result.nonZeroSaleDays() == 0) {
            return String.format(
                    "%s has insufficient history (%d of %d required days, %d sale days). "
                            + "Method %s over %d days estimates %s units/day (%s units over %d days), "
                            + "confidence %s, trend %s%%.",
                    label,
                    result.observedHistoryDays(),
                    minHistoryDays,
                    result.nonZeroSaleDays(),
                    result.method(),
                    result.windowDays(),
                    result.dailyRate().toPlainString(),
                    result.predictedDemand().toPlainString(),
                    result.horizonDays(),
                    result.confidence(),
                    formatTrend(result.trendPct()));
        }

        return String.format(
                "%s forecast using %s over %d days (%d observed days, %d sale days): "
                        + "%s units/day, %s total units over a %d-day horizon. "
                        + "Confidence: %s. 7-day trend: %s%%.",
                label,
                result.method(),
                result.windowDays(),
                result.observedHistoryDays(),
                result.nonZeroSaleDays(),
                result.dailyRate().toPlainString(),
                result.predictedDemand().toPlainString(),
                result.horizonDays(),
                result.confidence(),
                formatTrend(result.trendPct()));
    }

    private String formatTrend(final BigDecimal trendPct) {
        if (trendPct == null) {
            return "0.00";
        }
        return trendPct.signum() > 0 ? "+" + trendPct.toPlainString() : trendPct.toPlainString();
    }

    public record ExplanationResult(String text, ExplanationSource source) {
    }
}
