package ali.ragab.saas_multi_tennant_app.agents.rag;

import java.time.LocalDate;

public record RetrievalQuery(
        String query,
        KnowledgeSourceType sourceType,
        String vendorId,
        String sku,
        LocalDate documentDateFrom,
        LocalDate documentDateTo,
        Integer topK,
        Double minSimilarity
) {
    public static RetrievalQuery of(final String query) {
        return new RetrievalQuery(query, null, null, null, null, null, null, null);
    }
}
