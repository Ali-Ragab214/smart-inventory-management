package ali.ragab.saas_multi_tennant_app.agents.forecast;

import ali.ragab.saas_multi_tennant_app.agents.common.DeterministicLlmGateway;
import ali.ragab.saas_multi_tennant_app.agents.common.LlmGateway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ForecastExplanationServiceTest {

    private ForecastResult sampleResult(final int observedDays, final ForecastConfidence confidence) {
        return new ForecastResult(
                ForecastMethod.SES,
                28,
                14,
                new BigDecimal("4.2500"),
                new BigDecimal("59.50"),
                confidence,
                new BigDecimal("12.50"),
                "ses-v1-alpha-0.3",
                observedDays,
                observedDays);
    }

    @Test
    @DisplayName("Uses deterministic template when LLM explanation is disabled or deterministic gateway is active")
    void usesTemplateByDefault() {
        final ForecastExplanationService service = new ForecastExplanationService(new DeterministicLlmGateway());
        final ForecastResult result = sampleResult(5, ForecastConfidence.LOW);

        final ForecastExplanationService.ExplanationResult explanation =
                service.explain("SKU-118", "Steel Bolt M8", result, 14);

        assertEquals(ExplanationSource.TEMPLATE, explanation.source());
        assertTrue(explanation.text().contains("insufficient history"));
        assertTrue(explanation.text().contains("4.2500"));
        assertTrue(explanation.text().contains("59.50"));
    }

    @Test
    @DisplayName("Uses LLM explanation when enabled and falls back to template if LLM throws")
    void llmSuccessAndFailureFallback() {
        final LlmGateway llm = mock(LlmGateway.class);
        when(llm.modelName()).thenReturn("qwen2.5:3b");
        when(llm.complete(anyString(), anyString())).thenReturn("Steady demand of 4.2500 units/day.");

        final ForecastExplanationService service = new ForecastExplanationService(llm);
        ReflectionTestUtils.setField(service, "llmExplanationEnabled", true);
        final ForecastResult result = sampleResult(24, ForecastConfidence.HIGH);

        final ForecastExplanationService.ExplanationResult ok =
                service.explain("SKU-118", "Steel Bolt M8", result, 14);
        assertEquals(ExplanationSource.LLM, ok.source());
        assertEquals("Steady demand of 4.2500 units/day.", ok.text());

        when(llm.complete(anyString(), anyString())).thenThrow(new RuntimeException("LLM offline"));
        final ForecastExplanationService.ExplanationResult fallback =
                service.explain("SKU-118", "Steel Bolt M8", result, 14);
        assertEquals(ExplanationSource.TEMPLATE, fallback.source());
        assertTrue(fallback.text().contains("4.2500"));
        assertTrue(fallback.text().contains("HIGH"));
    }
}
