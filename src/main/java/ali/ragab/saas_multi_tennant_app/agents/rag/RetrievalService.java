package ali.ragab.saas_multi_tennant_app.agents.rag;

import ali.ragab.saas_multi_tennant_app.entities.KnowledgeDocument;
import ali.ragab.saas_multi_tennant_app.exceptions.InvalidRequestException;
import ali.ragab.saas_multi_tennant_app.repositories.KnowledgeDocumentRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

//responsible for the actual search in the knowledge base and return the suitable data for the user
@Service
public class RetrievalService {

    private final ChunkEmbeddingGenerator chunkEmbeddingGenerator;
    private final VectorStoreRepository vectorStoreRepository;
    private final KnowledgeDocumentRepository knowledgeDocumentRepository;
    private final int defaultTopK;
    private final double defaultMinSimilarity;

    public RetrievalService(
            final ChunkEmbeddingGenerator chunkEmbeddingGenerator,
            final VectorStoreRepository vectorStoreRepository,
            final KnowledgeDocumentRepository knowledgeDocumentRepository,
            @Value("${app.rag.retrieval.default-top-k:8}") final int defaultTopK,
            @Value("${app.rag.retrieval.min-similarity:0.55}") final double defaultMinSimilarity) {
        this.chunkEmbeddingGenerator = chunkEmbeddingGenerator;
        this.vectorStoreRepository = vectorStoreRepository;
        this.knowledgeDocumentRepository = knowledgeDocumentRepository;
        this.defaultTopK = defaultTopK;
        this.defaultMinSimilarity = defaultMinSimilarity;
    }

    public List<RetrievedChunk> retrieve(final RetrievalQuery query) {
        if (query == null || query.query() == null || query.query().isBlank()) {
            throw new InvalidRequestException("Retrieval query must not be blank");
        }

        final int effectiveTopK = query.topK() != null ? query.topK() : defaultTopK;
        final double effectiveMinSimilarity = query.minSimilarity() != null
                ? query.minSimilarity()
                : defaultMinSimilarity;

        final VectorSearchFilter filter = new VectorSearchFilter(
                query.sourceType(),
                query.vendorId(),
                query.sku(),
                query.documentDateFrom(),
                query.documentDateTo(),
                effectiveTopK);

        final float[] embedding = chunkEmbeddingGenerator.generate(query.query().trim());
        final List<VectorSearchResult> results = vectorStoreRepository.search(embedding, filter).stream()
                .filter(result -> result.similarity() >= effectiveMinSimilarity)
                .toList();

        if (results.isEmpty()) {
            return List.of();
        }

        final List<String> documentIds = results.stream()
                .map(VectorSearchResult::documentId)
                .distinct()
                .toList();

        final Map<String, String> titlesById = knowledgeDocumentRepository.findAllById(documentIds).stream()
                .collect(Collectors.toMap(KnowledgeDocument::getId, KnowledgeDocument::getTitle, (a, b) -> a));

        return results.stream()
                .map(result -> new RetrievedChunk(
                        result.chunkId(),
                        result.documentId(),
                        titlesById.getOrDefault(result.documentId(), "Unknown document"),
                        result.sourceType(),
                        result.vendorId(),
                        result.sku(),
                        result.documentDate(),
                        result.chunkIndex(),
                        result.content(),
                        result.cosineDistance(),
                        result.similarity()))
                .toList();
    }
}
