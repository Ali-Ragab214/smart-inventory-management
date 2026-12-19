package ali.ragab.saas_multi_tennant_app.agents.rag;

import ali.ragab.saas_multi_tennant_app.entities.RagQuery;
import ali.ragab.saas_multi_tennant_app.exceptions.InvalidRequestException;
import ali.ragab.saas_multi_tennant_app.repositories.RagQueryRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

@Service
@Slf4j
public class SimilaritySearchService {

    private final ChunkEmbeddingGenerator chunkEmbeddingGenerator;
    private final VectorStoreRepository vectorStoreRepository;
    private final RagQueryRepository ragQueryRepository;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate requiresNewWriteTransactions;
    private final String embeddingModelName;

    public SimilaritySearchService(
            final ChunkEmbeddingGenerator chunkEmbeddingGenerator,
            final VectorStoreRepository vectorStoreRepository,
            final RagQueryRepository ragQueryRepository,
            final ObjectMapper objectMapper,
            final PlatformTransactionManager transactionManager,
            @Value("${spring.ai.ollama.embedding.model:nomic-embed-text}") final String embeddingModelName) {
        this.chunkEmbeddingGenerator = chunkEmbeddingGenerator;
        this.vectorStoreRepository = vectorStoreRepository;
        this.ragQueryRepository = ragQueryRepository;
        this.objectMapper = objectMapper;
        this.requiresNewWriteTransactions = new TransactionTemplate(transactionManager);
        this.requiresNewWriteTransactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.requiresNewWriteTransactions.setReadOnly(false);
        this.embeddingModelName = embeddingModelName == null || embeddingModelName.isBlank()
                ? "unknown" : embeddingModelName.trim();
    }

    public List<VectorSearchResult> search(final String query, final VectorSearchFilter filter) {
        if (query == null || query.isBlank()) {
            throw new InvalidRequestException("Similarity search query must not be blank");
        }
        final String trimmedQuery = query.trim();
        final VectorSearchFilter effectiveFilter = filter == null ? VectorSearchFilter.defaults() : filter;
        final long startNanos = System.nanoTime();
        final List<VectorSearchResult> results = vectorStoreRepository.search(
                chunkEmbeddingGenerator.generate(trimmedQuery), effectiveFilter);
        final int latencyMs = (int) Math.min(
                Integer.MAX_VALUE, Math.max(0L, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos)));

        recordQuerySafely(trimmedQuery, effectiveFilter, results, latencyMs);
        return results;
    }

    private void recordQuerySafely(
            final String question,
            final VectorSearchFilter filter,
            final List<VectorSearchResult> results,
            final int latencyMs) {
        try {
            final RagQuery entry = buildRagQuery(question, filter, results, latencyMs);
            requiresNewWriteTransactions.executeWithoutResult(status -> ragQueryRepository.save(entry));
        } catch (final RuntimeException ex) {
            log.warn("Failed to record RAG retrieval audit entry for model={}", embeddingModelName, ex);
        }
    }

    private RagQuery buildRagQuery(
            final String question,
            final VectorSearchFilter filter,
            final List<VectorSearchResult> results,
            final int latencyMs) {
        final List<String> chunkIds = results.stream().map(VectorSearchResult::chunkId).toList();
        final Map<String, Object> filtersMap = new LinkedHashMap<>();
        if (filter.sourceType() != null) {
            filtersMap.put("sourceType", filter.sourceType().name());
        }
        if (filter.vendorId() != null) {
            filtersMap.put("vendorId", filter.vendorId());
        }
        if (filter.sku() != null) {
            filtersMap.put("sku", filter.sku());
        }
        if (filter.documentDateFrom() != null) {
            filtersMap.put("documentDateFrom", filter.documentDateFrom().toString());
        }
        if (filter.documentDateTo() != null) {
            filtersMap.put("documentDateTo", filter.documentDateTo().toString());
        }
        filtersMap.put("topK", filter.topK());

        return RagQuery.builder()
                .question(question)
                .answer(null)
                .retrievedChunkIds(objectMapper.valueToTree(chunkIds))
                .filters(objectMapper.valueToTree(filtersMap))
                .latencyMs(latencyMs)
                .model(embeddingModelName)
                .build();
    }
}
