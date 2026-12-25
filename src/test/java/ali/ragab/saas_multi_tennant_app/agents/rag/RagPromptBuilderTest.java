package ali.ragab.saas_multi_tennant_app.agents.rag;

import ali.ragab.saas_multi_tennant_app.responses.RagChatResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RagPromptBuilderTest {

    private final RagPromptBuilder builder = new RagPromptBuilder();

    @Test
    @DisplayName("Numbers chunks, strips control chars, and includes exact SQL last purchase price")
    void buildsGroundedPromptWithSanitizedContextAndExactPrice() {
        final List<RetrievedChunk> chunks = List.of(
                new RetrievedChunk("c-1", "d-1", "PO-2026-000010", KnowledgeSourceType.PURCHASE_ORDER_PRICE,
                        "v-1", "SKU-118", LocalDate.of(2026, 2, 1), 0, "Line\u0007 text\nwith tabs\there", 0.1, 0.9),
                new RetrievedChunk("c-2", "d-2", "Contract", KnowledgeSourceType.CONTRACT,
                        "v-1", "SKU-118", LocalDate.of(2026, 1, 1), 1, "Rebate 5% over 100 units", 0.2, 0.8)
        );
        final RagChatResponse.ExactLastPrice exact = RagChatResponse.ExactLastPrice.builder()
                .unitPrice(new BigDecimal("12.5000"))
                .currency("USD")
                .poReference("PO-2026-000010")
                .poDate(LocalDate.of(2026, 2, 1))
                .vendorId("v-1")
                .sku("SKU-118")
                .build();

        final String prompt = builder.buildUserPrompt("What did we last pay?\u0000", chunks, exact);

        assertTrue(prompt.contains("EXACT_LAST_PURCHASE_PRICE: 12.5000 USD on PO-2026-000010 (2026-02-01)"));
        assertTrue(prompt.contains("[1] Line text with tabs here"));
        assertTrue(prompt.contains("[2] Rebate 5% over 100 units"));
        assertFalse(prompt.contains("\u0007"));
        assertFalse(prompt.contains("\u0000"));
        assertTrue(builder.systemPrompt().toLowerCase().contains("cite"));
    }

    @Test
    @DisplayName("Omits chunks that exceed MAX_TOTAL_CONTEXT_CHARS and preserves citation numbering")
    void truncatesChunksExceedingTotalContextCap() {
        final String body = "A".repeat(RagPromptBuilder.MAX_CHUNK_CHARS);
        final List<RetrievedChunk> chunks = java.util.stream.IntStream.range(0, 8)
                .mapToObj(i -> new RetrievedChunk(
                        "c-" + i, "d-" + i, "Doc " + i, KnowledgeSourceType.CONTRACT,
                        "v-1", "SKU-118", LocalDate.of(2026, 2, 1), i,
                        "MARKER_" + i + " " + body, 0.1, 0.9 - (i * 0.01)))
                .toList();

        final List<RetrievedChunk> included = builder.selectChunksForContext(chunks);
        final String prompt = builder.buildUserPrompt("Question?", chunks, null);

        assertTrue(included.size() < chunks.size());
        for (int i = 0; i < included.size(); i++) {
            assertTrue(prompt.contains("[" + (i + 1) + "] MARKER_" + i));
        }
        for (int i = included.size(); i < chunks.size(); i++) {
            assertFalse(prompt.contains("MARKER_" + i));
        }
    }
}
