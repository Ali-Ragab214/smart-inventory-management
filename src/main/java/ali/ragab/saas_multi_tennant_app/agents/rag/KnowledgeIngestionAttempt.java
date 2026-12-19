package ali.ragab.saas_multi_tennant_app.agents.rag;

import java.time.LocalDate;

/** Immutable snapshot of the document state owned by one ingestion attempt. */
public record KnowledgeIngestionAttempt(
        String documentId,
        KnowledgeSourceType sourceType,
        String attemptId,
        long expectedVersion,
        KnowledgeDocumentStatus startingStatus,
        String startingContentHash,
        String vendorId,
        String sku,
        LocalDate documentDate
) {
}
