package ali.ragab.saas_multi_tennant_app.agents.rag;

import java.time.LocalDate;

public record VectorSearchResult(
        String chunkId,
        String documentId,
        int chunkIndex,
        String content,
        int tokenCount,
        KnowledgeSourceType sourceType,
        String vendorId,
        String sku,
        LocalDate documentDate,
        double cosineDistance,
        double similarity
) {
}
