package ali.ragab.saas_multi_tennant_app.agents.rag;

import ali.ragab.saas_multi_tennant_app.entities.RagQuery;
import ali.ragab.saas_multi_tennant_app.exceptions.InvalidRequestException;
import ali.ragab.saas_multi_tennant_app.repositories.RagQueryRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class SimilaritySearchServiceTest {

    private ChunkEmbeddingGenerator embeddingGenerator;
    private VectorStoreRepository vectorStoreRepository;
    private RagQueryRepository ragQueryRepository;
    private PlatformTransactionManager transactionManager;
    private SimilaritySearchService service;

    @BeforeEach
    void setUp() {
        embeddingGenerator = mock(ChunkEmbeddingGenerator.class);
        vectorStoreRepository = mock(VectorStoreRepository.class);
        ragQueryRepository = mock(RagQueryRepository.class);
        transactionManager = mock(PlatformTransactionManager.class);
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        service = new SimilaritySearchService(
                embeddingGenerator, vectorStoreRepository, ragQueryRepository,
                new ObjectMapper(), transactionManager, "nomic-embed-text");
    }

    @Test
    @DisplayName("Logs retrieval metadata, chunk ids, filters, latency, and model in a REQUIRES_NEW write transaction")
    void searchLogsRagQueryWithFiltersAndChunkIds() {
        final float[] embedding = new float[]{1.0f};
        final VectorSearchFilter filter = new VectorSearchFilter(
                KnowledgeSourceType.CONTRACT, "vendor-1", "SKU-118",
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31), 5);
        final List<VectorSearchResult> expected = List.of(
                new VectorSearchResult("chunk-1", "doc-1", 0, "text", 10,
                        KnowledgeSourceType.CONTRACT, "vendor-1", "SKU-118", LocalDate.of(2026, 2, 1), 0.1, 0.9),
                new VectorSearchResult("chunk-2", "doc-1", 1, "more", 8,
                        KnowledgeSourceType.CONTRACT, "vendor-1", "SKU-118", LocalDate.of(2026, 2, 1), 0.2, 0.8));
        when(embeddingGenerator.generate("payment terms")).thenReturn(embedding);
        when(vectorStoreRepository.search(embedding, filter)).thenReturn(expected);
        when(ragQueryRepository.save(any(RagQuery.class))).thenAnswer(inv -> inv.getArgument(0));

        final List<VectorSearchResult> actual = service.search("  payment terms  ", filter);

        assertEquals(expected, actual);
        final ArgumentCaptor<TransactionDefinition> txCaptor = ArgumentCaptor.forClass(TransactionDefinition.class);
        verify(transactionManager).getTransaction(txCaptor.capture());
        assertEquals(TransactionDefinition.PROPAGATION_REQUIRES_NEW, txCaptor.getValue().getPropagationBehavior());
        assertFalse(txCaptor.getValue().isReadOnly());

        final ArgumentCaptor<RagQuery> captor = ArgumentCaptor.forClass(RagQuery.class);
        verify(ragQueryRepository).save(captor.capture());
        final RagQuery saved = captor.getValue();
        assertEquals("payment terms", saved.getQuestion());
        assertNull(saved.getAnswer());
        assertEquals("nomic-embed-text", saved.getModel());
        assertTrue(saved.getLatencyMs() >= 0);
        assertEquals("chunk-1", saved.getRetrievedChunkIds().get(0).asString());
        assertEquals("chunk-2", saved.getRetrievedChunkIds().get(1).asString());
        assertEquals("CONTRACT", saved.getFilters().get("sourceType").asString());
        assertEquals("vendor-1", saved.getFilters().get("vendorId").asString());
        assertEquals("SKU-118", saved.getFilters().get("sku").asString());
        assertEquals("2026-01-01", saved.getFilters().get("documentDateFrom").asString());
        assertEquals("2026-12-31", saved.getFilters().get("documentDateTo").asString());
        assertEquals(5, saved.getFilters().get("topK").asInt());
    }

    @Test
    @DisplayName("Null filter applies default topK and still logs rag_queries")
    void searchWithNullFilterUsesDefaults() {
        final float[] embedding = new float[]{1.0f};
        when(embeddingGenerator.generate("clauses")).thenReturn(embedding);
        when(vectorStoreRepository.search(embedding, VectorSearchFilter.defaults())).thenReturn(List.of());

        assertTrue(service.search("clauses", null).isEmpty());

        final ArgumentCaptor<RagQuery> captor = ArgumentCaptor.forClass(RagQuery.class);
        verify(ragQueryRepository).save(captor.capture());
        assertEquals(10, captor.getValue().getFilters().get("topK").asInt());
        assertEquals(0, captor.getValue().getRetrievedChunkIds().size());
    }

    @Test
    @DisplayName("Query logging persistence failure does not break successful retrieval")
    void queryLoggingFailureDoesNotBreakRetrieval() {
        final float[] embedding = new float[]{1.0f};
        final List<VectorSearchResult> expected = List.of(
                new VectorSearchResult("chunk-1", "doc-1", 0, "text", 10,
                        KnowledgeSourceType.CONTRACT, "vendor-1", "SKU-118", LocalDate.of(2026, 2, 1), 0.1, 0.9));
        when(embeddingGenerator.generate("payment terms")).thenReturn(embedding);
        when(vectorStoreRepository.search(embedding, VectorSearchFilter.defaults())).thenReturn(expected);
        when(ragQueryRepository.save(any(RagQuery.class)))
                .thenThrow(new DataAccessResourceFailureException("rag_queries write failed"));

        final List<VectorSearchResult> actual = service.search("payment terms", null);

        assertEquals(expected, actual);
        verify(transactionManager).rollback(any());
    }

    @Test
    @DisplayName("Actual vector search failure still propagates without recording rag_queries")
    void vectorSearchFailureStillPropagates() {
        final float[] embedding = new float[]{1.0f};
        when(embeddingGenerator.generate("payment terms")).thenReturn(embedding);
        when(vectorStoreRepository.search(embedding, VectorSearchFilter.defaults()))
                .thenThrow(new DataAccessResourceFailureException("pgvector query failed"));

        assertThrows(DataAccessResourceFailureException.class, () -> service.search("payment terms", null));
        verifyNoInteractions(ragQueryRepository, transactionManager);
    }

    @Test
    @DisplayName("Blank query is rejected without calling embedding or persisting rag_queries")
    void blankQueryRejected() {
        assertThrows(InvalidRequestException.class, () -> service.search("   ", null));
        verifyNoInteractions(embeddingGenerator, vectorStoreRepository, ragQueryRepository, transactionManager);
    }
}
