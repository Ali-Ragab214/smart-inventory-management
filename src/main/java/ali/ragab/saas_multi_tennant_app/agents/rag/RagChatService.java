package ali.ragab.saas_multi_tennant_app.agents.rag;

import ali.ragab.saas_multi_tennant_app.agents.common.DeterministicLlmGateway;
import ali.ragab.saas_multi_tennant_app.agents.common.LlmGateway;
import ali.ragab.saas_multi_tennant_app.common.PageResponse;
import ali.ragab.saas_multi_tennant_app.entities.KnowledgeChunk;
import ali.ragab.saas_multi_tennant_app.entities.PurchaseOrder;
import ali.ragab.saas_multi_tennant_app.entities.PurchaseOrderLine;
import ali.ragab.saas_multi_tennant_app.entities.PurchaseOrderStatus;
import ali.ragab.saas_multi_tennant_app.entities.RagQuery;
import ali.ragab.saas_multi_tennant_app.exceptions.ResourceNotFoundException;
import ali.ragab.saas_multi_tennant_app.repositories.KnowledgeChunkRepository;
import ali.ragab.saas_multi_tennant_app.repositories.ProductRepository;
import ali.ragab.saas_multi_tennant_app.repositories.PurchaseOrderLineRepository;
import ali.ragab.saas_multi_tennant_app.repositories.RagQueryRepository;
import ali.ragab.saas_multi_tennant_app.requests.RagChatRequest;
import ali.ragab.saas_multi_tennant_app.responses.RagChatResponse;
import ali.ragab.saas_multi_tennant_app.responses.RagQueryHistoryResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

@Service
@Slf4j
public class RagChatService {

    private static final List<PurchaseOrderStatus> VALID_PRICE_STATUSES =
            List.of(PurchaseOrderStatus.APPROVED, PurchaseOrderStatus.FINALIZED);
    private static final int MAX_SNIPPET_LENGTH = 300;

    private final QueryFilterExtractor queryFilterExtractor;
    private final RetrievalService retrievalService;
    private final RagPromptBuilder ragPromptBuilder;
    private final LlmGateway llmGateway;
    private final ProductRepository productRepository;
    private final PurchaseOrderLineRepository purchaseOrderLineRepository;
    private final RagQueryRepository ragQueryRepository;
    private final KnowledgeChunkRepository knowledgeChunkRepository;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate requiresNewWriteTransactions;

    public RagChatService(
            final QueryFilterExtractor queryFilterExtractor,
            final RetrievalService retrievalService,
            final RagPromptBuilder ragPromptBuilder,
            final LlmGateway llmGateway,
            final ProductRepository productRepository,
            final PurchaseOrderLineRepository purchaseOrderLineRepository,
            final RagQueryRepository ragQueryRepository,
            final KnowledgeChunkRepository knowledgeChunkRepository,
            final ObjectMapper objectMapper,
            final PlatformTransactionManager transactionManager) {
        this.queryFilterExtractor = queryFilterExtractor;
        this.retrievalService = retrievalService;
        this.ragPromptBuilder = ragPromptBuilder;
        this.llmGateway = llmGateway;
        this.productRepository = productRepository;
        this.purchaseOrderLineRepository = purchaseOrderLineRepository;
        this.ragQueryRepository = ragQueryRepository;
        this.knowledgeChunkRepository = knowledgeChunkRepository;
        this.objectMapper = objectMapper;
        this.requiresNewWriteTransactions = new TransactionTemplate(transactionManager);
        this.requiresNewWriteTransactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.requiresNewWriteTransactions.setReadOnly(false);
    }

    public RagChatResponse chat(final RagChatRequest request) {
        final long startNanos = System.nanoTime();
        final String question = request.getQuestion().trim();

        final QueryFilterExtractor.ExtractedFilters extracted = queryFilterExtractor.extract(
                question, request.getVendorId(), request.getSku(), request.getSourceType());

        final RetrievalQuery retrievalQuery = new RetrievalQuery(
                question,
                extracted.sourceType(),
                extracted.vendorId(),
                extracted.sku(),
                null,
                null,
                request.getTopK(),
                null);

        final List<RetrievedChunk> includedChunks = ragPromptBuilder.selectChunksForContext(
                retrievalService.retrieve(retrievalQuery));
        if (includedChunks.isEmpty()) {
            final int latencyMs = elapsedMillis(startNanos);
            final String queryId = recordAuditSafely(
                    question,
                    DeterministicLlmGateway.NO_INFORMATION_ANSWER,
                    List.of(),
                    extracted,
                    request.getTopK(),
                    false,
                    null,
                    latencyMs);
            return RagChatResponse.builder()
                    .queryId(queryId)
                    .answer(DeterministicLlmGateway.NO_INFORMATION_ANSWER)
                    .grounded(false)
                    .sources(List.of())
                    .exactLastPrice(null)
                    .build();
        }

        final RagChatResponse.ExactLastPrice exactLastPrice =
                extracted.priceIntent()
                        && hasMatchingPurchaseOrderEvidence(includedChunks, extracted.vendorId(), extracted.sku())
                ? lookupExactLastPurchasePrice(extracted.vendorId(), extracted.sku())
                : null;

        final String userPrompt = ragPromptBuilder.buildUserPrompt(question, includedChunks, exactLastPrice);
        final String answer = llmGateway.complete(ragPromptBuilder.systemPrompt(), userPrompt);
        final List<RagChatResponse.SourceItem> sources = includedChunks.stream().map(this::toSourceItem).toList();
        final List<String> chunkIds = includedChunks.stream().map(RetrievedChunk::chunkId).toList();

        final int latencyMs = elapsedMillis(startNanos);
        final String queryId = recordAuditSafely(
                question,
                answer,
                chunkIds,
                extracted,
                request.getTopK(),
                true,
                exactLastPrice,
                latencyMs);

        return RagChatResponse.builder()
                .queryId(queryId)
                .answer(answer)
                .grounded(true)
                .sources(sources)
                .exactLastPrice(exactLastPrice)
                .build();
    }

    @Transactional(readOnly = true)
    public PageResponse<RagQueryHistoryResponse> getHistory(final int page, final int size) {
        final Page<RagQuery> result = ragQueryRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(page, size));
        final List<String> allChunkIds = result.getContent().stream()
                .flatMap(entry -> extractChunkIds(entry.getRetrievedChunkIds()).stream())
                .distinct()
                .toList();

        final Map<String, KnowledgeChunk> chunksById = loadActiveChunksById(allChunkIds);
        final Page<RagQueryHistoryResponse> mapped = result.map(entry -> toHistoryResponse(entry, chunksById));
        return PageResponse.of(mapped);
    }

    @Transactional(readOnly = true)
    public RagQueryHistoryResponse getById(final String queryId) {
        final RagQuery entry = ragQueryRepository.findById(queryId)
                .orElseThrow(() -> new ResourceNotFoundException("RAG query not found"));
        final List<String> chunkIds = extractChunkIds(entry.getRetrievedChunkIds());
        return toHistoryResponse(entry, loadActiveChunksById(chunkIds));
    }

    private boolean hasMatchingPurchaseOrderEvidence(
            final List<RetrievedChunk> chunks,
            final String vendorId,
            final String sku) {
        if (vendorId == null || sku == null) {
            return false;
        }
        return chunks.stream().anyMatch(chunk ->
                chunk.sourceType() == KnowledgeSourceType.PURCHASE_ORDER_PRICE
                        && vendorId.equals(chunk.vendorId())
                        && chunk.sku() != null
                        && sku.equalsIgnoreCase(chunk.sku()));
    }

    private RagChatResponse.ExactLastPrice lookupExactLastPurchasePrice(final String vendorId, final String sku) {
        if (vendorId == null || sku == null) {
            return null;
        }
        return productRepository.findByReferenceIgnoreCaseAndDeletedFalse(sku)
                .map(product -> purchaseOrderLineRepository.findPriceHistory(vendorId, product.getId(), VALID_PRICE_STATUSES))
                .filter(lines -> !lines.isEmpty())
                .map(List::getFirst)
                .map(line -> toExactLastPrice(line, vendorId, sku))
                .orElse(null);
    }

    private RagChatResponse.ExactLastPrice toExactLastPrice(
            final PurchaseOrderLine line, final String vendorId, final String sku) {
        final PurchaseOrder po = line.getPurchaseOrder();
        final LocalDate poDate = po.getFinalizedAt() != null
                ? po.getFinalizedAt().toLocalDate()
                : po.getApprovedAt() != null
                ? po.getApprovedAt().toLocalDate()
                : po.getCreatedAt() != null
                ? po.getCreatedAt().toLocalDate()
                : null;
        return RagChatResponse.ExactLastPrice.builder()
                .unitPrice(line.getUnitPrice())
                .currency(po.getCurrency())
                .poReference(po.getReference())
                .poDate(poDate)
                .vendorId(vendorId)
                .sku(sku)
                .build();
    }

    private RagChatResponse.SourceItem toSourceItem(final RetrievedChunk chunk) {
        return RagChatResponse.SourceItem.builder()
                .documentId(chunk.documentId())
                .title(chunk.documentTitle())
                .sourceType(chunk.sourceType())
                .vendorId(chunk.vendorId())
                .sku(chunk.sku())
                .docDate(chunk.documentDate())
                .chunkIndex(chunk.chunkIndex())
                .snippet(snippet(chunk.content()))
                .score(chunk.similarity())
                .build();
    }

    private RagQueryHistoryResponse toHistoryResponse(
            final RagQuery entry, final Map<String, KnowledgeChunk> chunksById) {
        final List<RagChatResponse.SourceItem> sources = extractChunkIds(entry.getRetrievedChunkIds()).stream()
                .map(chunksById::get)
                .filter(Objects::nonNull)
                .map(chunk -> RagChatResponse.SourceItem.builder()
                        .documentId(chunk.getDocument().getId())
                        .title(chunk.getDocument().getTitle())
                        .sourceType(chunk.getSourceType())
                        .vendorId(chunk.getVendorId())
                        .sku(chunk.getSku())
                        .docDate(chunk.getDocDate())
                        .chunkIndex(chunk.getChunkIndex())
                        .snippet(snippet(chunk.getContent()))
                        .score(null)
                        .build())
                .toList();

        return RagQueryHistoryResponse.builder()
                .queryId(entry.getId())
                .question(entry.getQuestion())
                .answer(entry.getAnswer())
                .model(entry.getModel())
                .latencyMs(entry.getLatencyMs())
                .createdAt(entry.getCreatedAt())
                .createdBy(entry.getCreatedBy())
                .sources(sources)
                .build();
    }

    private Map<String, KnowledgeChunk> loadActiveChunksById(final List<String> chunkIds) {
        if (chunkIds.isEmpty()) {
            return Map.of();
        }
        return knowledgeChunkRepository.findActiveByIdsWithDocument(chunkIds).stream()
                .collect(Collectors.toMap(KnowledgeChunk::getId, c -> c, (a, b) -> a));
    }

    private List<String> extractChunkIds(final JsonNode node) {
        if (node == null || !node.isArray()) {
            return List.of();
        }
        final List<String> ids = new ArrayList<>();
        for (final JsonNode item : node) {
            if (item != null && item.isString() && !item.asString().isBlank()) {
                ids.add(item.asString());
            }
        }
        return ids;
    }

    private String recordAuditSafely(
            final String question,
            final String answer,
            final List<String> chunkIds,
            final QueryFilterExtractor.ExtractedFilters filters,
            final Integer topK,
            final boolean grounded,
            final RagChatResponse.ExactLastPrice exactLastPrice,
            final int latencyMs) {
        try {
            final Map<String, Object> filtersMap = new LinkedHashMap<>();
            if (filters.sourceType() != null) {
                filtersMap.put("sourceType", filters.sourceType().name());
            }
            if (filters.vendorId() != null) {
                filtersMap.put("vendorId", filters.vendorId());
            }
            if (filters.sku() != null) {
                filtersMap.put("sku", filters.sku());
            }
            if (topK != null) {
                filtersMap.put("topK", topK);
            }
            filtersMap.put("grounded", grounded);
            if (exactLastPrice != null) {
                filtersMap.put("exactPoReference", exactLastPrice.getPoReference());
                filtersMap.put("exactUnitPrice", exactLastPrice.getUnitPrice().toPlainString());
                filtersMap.put("exactCurrency", exactLastPrice.getCurrency());
            }

            final RagQuery entry = RagQuery.builder()
                    .question(question)
                    .answer(answer)
                    .retrievedChunkIds(objectMapper.valueToTree(chunkIds))
                    .filters(objectMapper.valueToTree(filtersMap))
                    .latencyMs(latencyMs)
                    .model(llmGateway.modelName())
                    .build();

            return requiresNewWriteTransactions.execute(status -> ragQueryRepository.save(entry).getId());
        } catch (final RuntimeException ex) {
            log.warn("Failed to record RAG chat audit entry for model={}", llmGateway.modelName(), ex);
            return null;
        }
    }

    private String snippet(final String content) {
        if (content == null) {
            return "";
        }
        final String trimmed = content.trim();
        return trimmed.length() <= MAX_SNIPPET_LENGTH
                ? trimmed
                : trimmed.substring(0, MAX_SNIPPET_LENGTH).trim() + "...";
    }

    private int elapsedMillis(final long startNanos) {
        return (int) Math.min(Integer.MAX_VALUE, Math.max(0L, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos)));
    }
}
