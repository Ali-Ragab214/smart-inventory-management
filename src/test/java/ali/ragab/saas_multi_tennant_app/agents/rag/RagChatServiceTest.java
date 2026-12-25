package ali.ragab.saas_multi_tennant_app.agents.rag;

import ali.ragab.saas_multi_tennant_app.agents.common.DeterministicLlmGateway;
import ali.ragab.saas_multi_tennant_app.entities.Product;
import ali.ragab.saas_multi_tennant_app.entities.PurchaseOrder;
import ali.ragab.saas_multi_tennant_app.entities.PurchaseOrderLine;
import ali.ragab.saas_multi_tennant_app.entities.RagQuery;
import ali.ragab.saas_multi_tennant_app.repositories.KnowledgeChunkRepository;
import ali.ragab.saas_multi_tennant_app.repositories.ProductRepository;
import ali.ragab.saas_multi_tennant_app.repositories.PurchaseOrderLineRepository;
import ali.ragab.saas_multi_tennant_app.repositories.RagQueryRepository;
import ali.ragab.saas_multi_tennant_app.requests.RagChatRequest;
import ali.ragab.saas_multi_tennant_app.responses.RagChatResponse;
import ali.ragab.saas_multi_tennant_app.responses.RagQueryHistoryResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class RagChatServiceTest {

    private QueryFilterExtractor filterExtractor;
    private RetrievalService retrievalService;
    private ProductRepository productRepository;
    private PurchaseOrderLineRepository purchaseOrderLineRepository;
    private RagQueryRepository ragQueryRepository;
    private KnowledgeChunkRepository knowledgeChunkRepository;
    private RagChatService service;

    @BeforeEach
    void setUp() {
        filterExtractor = mock(QueryFilterExtractor.class);
        retrievalService = mock(RetrievalService.class);
        productRepository = mock(ProductRepository.class);
        purchaseOrderLineRepository = mock(PurchaseOrderLineRepository.class);
        ragQueryRepository = mock(RagQueryRepository.class);
        knowledgeChunkRepository = mock(KnowledgeChunkRepository.class);

        final PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
        when(txManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        when(ragQueryRepository.save(any(RagQuery.class))).thenAnswer(inv -> {
            final RagQuery q = inv.getArgument(0);
            return RagQuery.builder()
                    .id("rq-1")
                    .question(q.getQuestion())
                    .answer(q.getAnswer())
                    .retrievedChunkIds(q.getRetrievedChunkIds())
                    .filters(q.getFilters())
                    .latencyMs(q.getLatencyMs())
                    .model(q.getModel())
                    .build();
        });

        service = new RagChatService(
                filterExtractor,
                retrievalService,
                new RagPromptBuilder(),
                new DeterministicLlmGateway(),
                productRepository,
                purchaseOrderLineRepository,
                ragQueryRepository,
                knowledgeChunkRepository,
                new ObjectMapper(),
                txManager);
    }

    @Test
    @DisplayName("Refuses with empty sources when no chunks meet similarity threshold (does not bypass via SQL)")
    void refusesWhenNoChunksMeetThreshold() {
        when(filterExtractor.extract(any(), any(), any(), any()))
                .thenReturn(new QueryFilterExtractor.ExtractedFilters("v-1", "SKU-118", KnowledgeSourceType.PURCHASE_ORDER_PRICE, true));
        when(retrievalService.retrieve(any())).thenReturn(List.of());

        final RagChatResponse response = service.chat(RagChatRequest.builder()
                .question("What did we last pay vendor X for SKU-118?")
                .build());

        assertFalse(response.isGrounded());
        assertTrue(response.getSources().isEmpty());
        assertNull(response.getExactLastPrice());
        assertEquals(DeterministicLlmGateway.NO_INFORMATION_ANSWER, response.getAnswer());
        assertEquals("rq-1", response.getQueryId());
        verifyNoInteractions(productRepository, purchaseOrderLineRepository);
        verify(ragQueryRepository, times(1)).save(any(RagQuery.class));
    }

    @Test
    @DisplayName("Combines retrieved chunks with exact SQL last price and writes exactly one rag_queries row")
    void returnsGroundedExactPriceAndSingleAuditRow() {
        when(filterExtractor.extract(any(), any(), any(), any()))
                .thenReturn(new QueryFilterExtractor.ExtractedFilters("v-1", "SKU-118", KnowledgeSourceType.PURCHASE_ORDER_PRICE, true));
        when(retrievalService.retrieve(any())).thenReturn(List.of(
                new RetrievedChunk("c-1", "d-1", "PO-2026-000010", KnowledgeSourceType.PURCHASE_ORDER_PRICE,
                        "v-1", "SKU-118", LocalDate.of(2026, 2, 1), 0, "PO-2026-000010 SKU-118 unit price 12.5000 USD", 0.08, 0.92)
        ));
        when(productRepository.findByReferenceIgnoreCaseAndDeletedFalse("SKU-118"))
                .thenReturn(Optional.of(Product.builder().id("p-1").reference("SKU-118").build()));

        final PurchaseOrder po = PurchaseOrder.builder()
                .reference("PO-2026-000010")
                .currency("USD")
                .finalizedAt(LocalDateTime.of(2026, 2, 1, 10, 0))
                .build();
        final PurchaseOrderLine line = PurchaseOrderLine.builder()
                .purchaseOrder(po)
                .unitPrice(new BigDecimal("12.5000"))
                .build();
        when(purchaseOrderLineRepository.findPriceHistory(eq("v-1"), eq("p-1"), anyList()))
                .thenReturn(List.of(line));

        final RagChatResponse response = service.chat(RagChatRequest.builder()
                .question("What did we last pay vendor X for SKU-118?")
                .build());

        assertTrue(response.isGrounded());
        assertEquals("rq-1", response.getQueryId());
        assertEquals(1, response.getSources().size());
        assertNotNull(response.getExactLastPrice());
        assertEquals(new BigDecimal("12.5000"), response.getExactLastPrice().getUnitPrice());
        assertTrue(response.getAnswer().contains("12.5000 USD"));
        assertTrue(response.getAnswer().contains("[1]"));

        final ArgumentCaptor<RagQuery> captor = ArgumentCaptor.forClass(RagQuery.class);
        verify(ragQueryRepository, times(1)).save(captor.capture());
        assertEquals(DeterministicLlmGateway.MODEL_NAME, captor.getValue().getModel());
        assertEquals(1, captor.getValue().getRetrievedChunkIds().size());
    }

    @Test
    @DisplayName("History detail skips missing or deleted chunks gracefully")
    void historySkipsMissingChunks() {
        final ObjectMapper mapper = new ObjectMapper();
        when(ragQueryRepository.findById("rq-1")).thenReturn(Optional.of(RagQuery.builder()
                .id("rq-1")
                .question("Old question")
                .answer("Old answer")
                .retrievedChunkIds(mapper.valueToTree(List.of("deleted-chunk")))
                .filters(mapper.createObjectNode())
                .latencyMs(12)
                .model("deterministic-template")
                .build()));
        when(knowledgeChunkRepository.findActiveByIdsWithDocument(List.of("deleted-chunk")))
                .thenReturn(List.of());

        final RagQueryHistoryResponse detail = service.getById("rq-1");

        assertEquals("rq-1", detail.getQueryId());
        assertTrue(detail.getSources().isEmpty());
    }

    @Test
    @DisplayName("Price intent with CONTRACT-only retrieved context does not attach exact SQL price")
    void doesNotAttachExactPriceForContractOnlyContext() {
        when(filterExtractor.extract(any(), any(), any(), any()))
                .thenReturn(new QueryFilterExtractor.ExtractedFilters("v-1", "SKU-118", KnowledgeSourceType.CONTRACT, true));
        when(retrievalService.retrieve(any())).thenReturn(List.of(
                new RetrievedChunk("c-contract", "d-contract", "MSA", KnowledgeSourceType.CONTRACT,
                        "v-1", "SKU-118", LocalDate.of(2026, 1, 1), 0, "Contract terms for SKU-118", 0.1, 0.9)
        ));

        final RagChatResponse response = service.chat(RagChatRequest.builder()
                .question("What did we last pay vendor X for SKU-118?")
                .sourceType(KnowledgeSourceType.CONTRACT)
                .build());

        assertTrue(response.isGrounded());
        assertNull(response.getExactLastPrice());
        verifyNoInteractions(productRepository, purchaseOrderLineRepository);
    }

    @Test
    @DisplayName("PO evidence with mismatched vendor or SKU does not trigger exact SQL price lookup")
    void doesNotAttachExactPriceForMismatchedPoEvidence() {
        when(filterExtractor.extract(any(), any(), any(), any()))
                .thenReturn(new QueryFilterExtractor.ExtractedFilters("v-1", "SKU-118", KnowledgeSourceType.PURCHASE_ORDER_PRICE, true));
        when(retrievalService.retrieve(any())).thenReturn(List.of(
                new RetrievedChunk("c-other-vendor", "d-1", "PO-Other", KnowledgeSourceType.PURCHASE_ORDER_PRICE,
                        "v-other", "SKU-118", LocalDate.of(2026, 2, 1), 0, "Other vendor PO", 0.1, 0.9),
                new RetrievedChunk("c-other-sku", "d-2", "PO-Sku", KnowledgeSourceType.PURCHASE_ORDER_PRICE,
                        "v-1", "SKU-999", LocalDate.of(2026, 2, 1), 0, "Different SKU PO", 0.1, 0.89)
        ));

        final RagChatResponse response = service.chat(RagChatRequest.builder()
                .question("What did we last pay vendor X for SKU-118?")
                .build());

        assertTrue(response.isGrounded());
        assertNull(response.getExactLastPrice());
        verifyNoInteractions(productRepository, purchaseOrderLineRepository);
    }

    @Test
    @DisplayName("Prompt truncation keeps included chunks, returned sources, and audited chunk IDs identical")
    void truncationExcludesOmittedChunksFromSourcesAndAudit() {
        final String largeBody = "B".repeat(RagPromptBuilder.MAX_CHUNK_CHARS);
        final List<RetrievedChunk> retrieved = java.util.stream.IntStream.range(0, 8)
                .mapToObj(i -> new RetrievedChunk(
                        "chunk-" + i, "doc-" + i, "Doc " + i, KnowledgeSourceType.CONTRACT,
                        "v-1", "SKU-118", LocalDate.of(2026, 2, 1), i,
                        "TOKEN_" + i + " " + largeBody, 0.1, 0.9 - (i * 0.01)))
                .toList();

        when(filterExtractor.extract(any(), any(), any(), any()))
                .thenReturn(new QueryFilterExtractor.ExtractedFilters("v-1", "SKU-118", KnowledgeSourceType.CONTRACT, false));
        when(retrievalService.retrieve(any())).thenReturn(retrieved);

        final RagChatResponse response = service.chat(RagChatRequest.builder()
                .question("Summarize the contract terms")
                .build());

        final int expectedCount = new RagPromptBuilder().selectChunksForContext(retrieved).size();
        assertTrue(expectedCount < retrieved.size());
        assertEquals(expectedCount, response.getSources().size());

        final ArgumentCaptor<RagQuery> captor = ArgumentCaptor.forClass(RagQuery.class);
        verify(ragQueryRepository, times(1)).save(captor.capture());
        final var auditedIds = captor.getValue().getRetrievedChunkIds();
        assertEquals(expectedCount, auditedIds.size());
        for (int i = 0; i < expectedCount; i++) {
            assertEquals("doc-" + i, response.getSources().get(i).getDocumentId());
            assertEquals("chunk-" + i, auditedIds.get(i).asString());
        }
    }
}
