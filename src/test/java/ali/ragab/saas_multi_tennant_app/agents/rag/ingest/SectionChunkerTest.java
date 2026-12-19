package ali.ragab.saas_multi_tennant_app.agents.rag.ingest;

import ali.ragab.saas_multi_tennant_app.agents.rag.KnowledgeSourceType;
import ali.ragab.saas_multi_tennant_app.exceptions.InvalidRequestException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SectionChunkerTest {

    private final TextNormalizer textNormalizer = new TextNormalizer();
    private final TokenEstimator tokenEstimator = new TokenEstimator();
    private final SectionChunker chunker = new SectionChunker(textNormalizer, tokenEstimator);

    @Test
    @DisplayName("Short contract produces one chunk with preserved metadata")
    void shortContractProducesSingleChunkWithMetadata() {
        final LocalDate docDate = LocalDate.of(2026, 1, 15);
        final List<ChunkResult> chunks = chunker.chunk(
                "1. Pricing Terms\nUnit price for SKU-118 is 12.50 USD.\n\n2. Delivery\nLead time is 7 days.",
                "vendor-1", "SKU-118", docDate);

        assertEquals(1, chunks.size());
        final ChunkResult chunk = chunks.getFirst();
        assertEquals(0, chunk.chunkIndex());
        assertEquals(KnowledgeSourceType.CONTRACT, chunk.sourceType());
        assertEquals("vendor-1", chunk.vendorId());
        assertEquals("SKU-118", chunk.sku());
        assertEquals(docDate, chunk.documentDate());
        assertTrue(chunk.tokenCount() > 0);
        assertTrue(chunk.content().contains("1. Pricing Terms"));
        assertTrue(chunk.content().contains("2. Delivery"));
    }

    @Test
    @DisplayName("Long multi-section contract splits near target size and adds overlap context")
    void longContractSplitsOnBoundariesWithOverlap() {
        final String sectionBody = "Supplier agrees to deliver industrial fasteners within agreed lead times "
                + "and maintain quality certificates for every shipment. ";
        final String contract = "1. Scope\n" + sectionBody.repeat(60)
                + "\n\n2. Pricing\n" + sectionBody.repeat(60)
                + "\n\n# Termination\n" + sectionBody.repeat(60);

        final List<ChunkResult> chunks = chunker.chunk(contract, "vendor-2", "SKU-200", LocalDate.of(2026, 2, 1));

        assertTrue(chunks.size() >= 3, "Expected contract to split into multiple chunks");
        for (int i = 0; i < chunks.size(); i++) {
            final ChunkResult chunk = chunks.get(i);
            assertEquals(i, chunk.chunkIndex());
            assertEquals(KnowledgeSourceType.CONTRACT, chunk.sourceType());
            assertEquals("vendor-2", chunk.vendorId());
            assertEquals("SKU-200", chunk.sku());
            if (i > 0) {
                assertTrue(chunk.content().startsWith("Context from previous section:\n"),
                        "Expected overlap prefix on chunk " + i);
            }
            // Base target is 700 tokens plus up to ~80 overlap tokens and prefix line.
            assertTrue(chunk.tokenCount() <= 920,
                    "Chunk " + i + " exceeded expected token bound: " + chunk.tokenCount());
        }
    }

    @Test
    @DisplayName("Blank contract text is rejected")
    void blankContractThrows() {
        assertThrows(InvalidRequestException.class,
                () -> chunker.chunk("   \n\t  ", "vendor-1", null, null));
    }
}
