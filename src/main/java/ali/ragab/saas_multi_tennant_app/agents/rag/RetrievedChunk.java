package ali.ragab.saas_multi_tennant_app.agents.rag;

import java.time.LocalDate;

//this record represents a chunk of retrieved information from a knowledge source. It contains metadata about the chunk, such as its ID, the document it belongs to, the source type, vendor and SKU information, the date of the document, the index of the chunk within the document, the content of the chunk itself, and metrics related to its retrieval, such as cosine distance and similarity score.
//يعني دا اللي رجع
public record RetrievedChunk(
        String chunkId,
        String documentId,
        String documentTitle,
        KnowledgeSourceType sourceType,
        String vendorId,
        String sku,
        LocalDate documentDate,
        int chunkIndex,
        String content,
        double cosineDistance,
        double similarity
) {
}
