package ali.ragab.saas_multi_tennant_app.agents.rag;

import ali.ragab.saas_multi_tennant_app.exceptions.InvalidRequestException;

import java.time.LocalDate;

//this record is responsible for filtering the vector search results based on the provided criteria
public record VectorSearchFilter(
        KnowledgeSourceType sourceType,
        String vendorId,
        String sku,
        LocalDate documentDateFrom,
        LocalDate documentDateTo,
        Integer topK
) {
    //if the user does not determine the number of results to return it will be set to 10 by default and the maximum number of results that can be returned is 100
    private static final int DEFAULT_TOP_K = 10;
    private static final int MAX_TOP_K = 100;

    public VectorSearchFilter {
        rejectBlank("Vendor id", vendorId);
        rejectBlank("SKU", sku);

        if (documentDateFrom != null && documentDateTo != null && documentDateFrom.isAfter(documentDateTo)) {
            throw new InvalidRequestException("Document date range is invalid");
        }
        topK = topK == null ? DEFAULT_TOP_K : topK;
        if (topK < 1 || topK > MAX_TOP_K) {
            throw new InvalidRequestException("topK must be between 1 and 100");
        }
    }

    public static VectorSearchFilter defaults() {
        return new VectorSearchFilter(
                null, null, null, null, null, DEFAULT_TOP_K
        );
    }

    private static void rejectBlank(final String field, final String value) {
        if (value != null && value.isBlank()) {
            throw new InvalidRequestException(field + " must not be blank when supplied");
        }
    }
}
