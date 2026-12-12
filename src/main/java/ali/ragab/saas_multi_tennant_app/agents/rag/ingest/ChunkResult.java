package ali.ragab.saas_multi_tennant_app.agents.rag.ingest;

import ali.ragab.saas_multi_tennant_app.agents.rag.KnowledgeSourceType;
import ali.ragab.saas_multi_tennant_app.exceptions.InvalidRequestException;

import java.time.LocalDate;

public record ChunkResult(
        String content,
        int chunkIndex,
        int tokenCount,
        KnowledgeSourceType sourceType,
        String vendorId,
        String sku,
        LocalDate documentDate
) {
    public ChunkResult {
        if (content == null || content.isBlank()) {
            throw new InvalidRequestException("Chunk content must not be blank");
        }
        if (chunkIndex < 0) {
            throw new InvalidRequestException("Chunk index must not be negative");
        }
        if (tokenCount < 0) {
            throw new InvalidRequestException("Chunk token count must not be negative");
        }
        if (sourceType == null) {
            throw new InvalidRequestException("Chunk source type is required");
        }
    }
}
