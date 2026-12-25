package ali.ragab.saas_multi_tennant_app.agents.common;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeterministicLlmGatewayTest {

    private final DeterministicLlmGateway gateway = new DeterministicLlmGateway();

    @Test
    @DisplayName("Returns grounded exact price and citation when both are present")
    void returnsExactPriceWithCitation() {
        final String userPrompt = """
                Question: What did we last pay Acme for SKU-118?
                EXACT_LAST_PURCHASE_PRICE: 12.5000 USD on PO-2026-000010 (2026-02-01)
                Context:
                [1] Purchase Order PO-2026-000010 for Acme SKU-118 at 12.5000 USD
                """;

        final String answer = gateway.complete("system", userPrompt);

        assertTrue(answer.contains("12.5000 USD"));
        assertTrue(answer.contains("PO-2026-000010"));
        assertTrue(answer.contains("[1]"));
        assertEquals(DeterministicLlmGateway.MODEL_NAME, gateway.modelName());
    }

    @Test
    @DisplayName("Returns chunk summary with citation when no exact price block exists")
    void returnsChunkSummaryWithCitation() {
        final String userPrompt = """
                Question: What are the payment terms?
                Context:
                [1] Net 30 days from invoice date.
                """;

        final String answer = gateway.complete("system", userPrompt);

        assertTrue(answer.contains("Net 30 days from invoice date."));
        assertTrue(answer.contains("[1]"));
    }

    @Test
    @DisplayName("Refuses when context is empty or blank")
    void refusesWhenContextIsMissing() {
        assertEquals(DeterministicLlmGateway.NO_INFORMATION_ANSWER, gateway.complete("system", ""));
        assertEquals(DeterministicLlmGateway.NO_INFORMATION_ANSWER, gateway.complete("system", "Question: Hello?"));
        assertEquals("{}", gateway.completeJson("system", "prompt"));
    }
}
