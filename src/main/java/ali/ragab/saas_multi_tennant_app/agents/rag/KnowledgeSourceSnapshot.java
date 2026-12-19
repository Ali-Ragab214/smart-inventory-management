package ali.ragab.saas_multi_tennant_app.agents.rag;

import ali.ragab.saas_multi_tennant_app.agents.rag.ingest.ChunkResult;

import java.time.LocalDate;
import java.util.List;

public record KnowledgeSourceSnapshot(
        KnowledgeSourceType sourceType,
        String sourceRefId,
        String title,
        String vendorId,
        LocalDate documentDate,
        String content,
        String fingerprint,
        List<ChunkResult> chunks
) {
    public KnowledgeSourceSnapshot {
        chunks = List.copyOf(chunks);
    }
}
