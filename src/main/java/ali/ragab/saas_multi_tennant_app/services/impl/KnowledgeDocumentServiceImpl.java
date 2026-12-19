package ali.ragab.saas_multi_tennant_app.services.impl;

import ali.ragab.saas_multi_tennant_app.agents.rag.EmbeddingGenerationException;
import ali.ragab.saas_multi_tennant_app.agents.rag.KnowledgeDocumentStatus;
import ali.ragab.saas_multi_tennant_app.agents.rag.KnowledgeIngestionService;
import ali.ragab.saas_multi_tennant_app.agents.rag.KnowledgeSourceDocumentLifecycleService;
import ali.ragab.saas_multi_tennant_app.agents.rag.KnowledgeSourceSnapshot;
import ali.ragab.saas_multi_tennant_app.agents.rag.KnowledgeSourceSnapshotService;
import ali.ragab.saas_multi_tennant_app.agents.rag.KnowledgeSourceType;
import ali.ragab.saas_multi_tennant_app.agents.rag.SourceSnapshotSupersededException;
import ali.ragab.saas_multi_tennant_app.agents.rag.StockReportPeriod;
import ali.ragab.saas_multi_tennant_app.agents.rag.VectorStoreRepository;
import ali.ragab.saas_multi_tennant_app.agents.rag.ingest.ChunkResult;
import ali.ragab.saas_multi_tennant_app.agents.rag.ingest.SectionChunker;
import ali.ragab.saas_multi_tennant_app.agents.rag.ingest.UploadFileValidator;
import ali.ragab.saas_multi_tennant_app.agents.rag.ingest.ValidatedUpload;
import ali.ragab.saas_multi_tennant_app.common.PageResponse;
import ali.ragab.saas_multi_tennant_app.entities.KnowledgeDocument;
import ali.ragab.saas_multi_tennant_app.exceptions.ConflictException;
import ali.ragab.saas_multi_tennant_app.exceptions.InvalidRequestException;
import ali.ragab.saas_multi_tennant_app.exceptions.ResourceNotFoundException;
import ali.ragab.saas_multi_tennant_app.mappers.KnowledgeDocumentMapper;
import ali.ragab.saas_multi_tennant_app.repositories.KnowledgeChunkRepository;
import ali.ragab.saas_multi_tennant_app.repositories.KnowledgeDocumentRepository;
import ali.ragab.saas_multi_tennant_app.repositories.KnowledgeDocumentRepository.KnowledgeDocumentSourceRefRow;
import ali.ragab.saas_multi_tennant_app.repositories.ProductRepository;
import ali.ragab.saas_multi_tennant_app.repositories.PurchaseOrderRepository;
import ali.ragab.saas_multi_tennant_app.repositories.VendorRepository;
import ali.ragab.saas_multi_tennant_app.requests.KnowledgeReindexRequest;
import ali.ragab.saas_multi_tennant_app.requests.KnowledgeUploadRequest;
import ali.ragab.saas_multi_tennant_app.responses.KnowledgeDocumentResponse;
import ali.ragab.saas_multi_tennant_app.responses.KnowledgeReindexResponse;
import ali.ragab.saas_multi_tennant_app.services.KnowledgeDocumentService;
import jakarta.persistence.EntityNotFoundException;
import jakarta.persistence.criteria.Predicate;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Service
@Slf4j
public class KnowledgeDocumentServiceImpl implements KnowledgeDocumentService {

    private static final int MAX_PAGE_SIZE = 100;
    private static final int MAX_TITLE_LENGTH = 500;
    private static final int MAX_SOURCE_REF_LENGTH = 255;
    private static final int BATCH_SIZE = 100;
    private static final int SNAPSHOT_RETRIES = 3;

    private final KnowledgeDocumentRepository knowledgeDocumentRepository;
    private final KnowledgeChunkRepository knowledgeChunkRepository;
    private final VendorRepository vendorRepository;
    private final ProductRepository productRepository;
    private final PurchaseOrderRepository purchaseOrderRepository;
    private final UploadFileValidator uploadFileValidator;
    private final SectionChunker sectionChunker;
    private final KnowledgeIngestionService knowledgeIngestionService;
    private final KnowledgeSourceSnapshotService sourceSnapshotService;
    private final KnowledgeSourceDocumentLifecycleService sourceDocumentLifecycle;
    private final VectorStoreRepository vectorStoreRepository;
    private final KnowledgeDocumentMapper knowledgeDocumentMapper;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate requiresNewTransactions;

    public KnowledgeDocumentServiceImpl(
            final KnowledgeDocumentRepository knowledgeDocumentRepository,
            final KnowledgeChunkRepository knowledgeChunkRepository,
            final VendorRepository vendorRepository,
            final ProductRepository productRepository,
            final PurchaseOrderRepository purchaseOrderRepository,
            final UploadFileValidator uploadFileValidator,
            final SectionChunker sectionChunker,
            final KnowledgeIngestionService knowledgeIngestionService,
            final KnowledgeSourceSnapshotService sourceSnapshotService,
            final KnowledgeSourceDocumentLifecycleService sourceDocumentLifecycle,
            final VectorStoreRepository vectorStoreRepository,
            final KnowledgeDocumentMapper knowledgeDocumentMapper,
            final ObjectMapper objectMapper,
            final PlatformTransactionManager transactionManager) {
        this.knowledgeDocumentRepository = knowledgeDocumentRepository;
        this.knowledgeChunkRepository = knowledgeChunkRepository;
        this.vendorRepository = vendorRepository;
        this.productRepository = productRepository;
        this.purchaseOrderRepository = purchaseOrderRepository;
        this.uploadFileValidator = uploadFileValidator;
        this.sectionChunker = sectionChunker;
        this.knowledgeIngestionService = knowledgeIngestionService;
        this.sourceSnapshotService = sourceSnapshotService;
        this.sourceDocumentLifecycle = sourceDocumentLifecycle;
        this.vectorStoreRepository = vectorStoreRepository;
        this.knowledgeDocumentMapper = knowledgeDocumentMapper;
        this.objectMapper = objectMapper;
        this.requiresNewTransactions = new TransactionTemplate(transactionManager);
        this.requiresNewTransactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Override
    public KnowledgeDocumentResponse upload(final KnowledgeUploadRequest request) {
        if (request == null) {
            throw new InvalidRequestException("Upload request is required");
        }
        if (request.getSourceType() == null) {
            throw new InvalidRequestException("Source type is required");
        }
        if (request.getSourceType() != KnowledgeSourceType.CONTRACT) {
            throw new InvalidRequestException(
                    "Only CONTRACT documents can be uploaded directly; other sources are ingested from business records");
        }

        final ValidatedUpload validatedUpload = uploadFileValidator.validate(request.getFile());
        final String vendorId = normalizeOptional("Vendor id", request.getVendorId());
        if (vendorId != null) {
            vendorRepository.findByIdAndDeletedFalse(vendorId)
                    .orElseThrow(() -> new EntityNotFoundException("Vendor does not exist"));
        }
        final String sku = normalizeOptional("SKU", request.getSku());
        final LocalDate docDate = request.getDocDate();
        final String title = resolveTitle(request.getTitle(), validatedUpload.originalFilename());
        final String sourceRefId = resolveSourceRefId(request.getSourceRefId());

        final String documentId = prepareContractDocument(
                sourceRefId, vendorId, sku, docDate, title, validatedUpload);

        try {
            knowledgeIngestionService.ingestContract(documentId, validatedUpload);
        } catch (final EmbeddingGenerationException | InvalidRequestException | IllegalStateException ex) {
            log.warn("Contract ingestion failed for document {}", documentId, ex);
        }

        return findById(documentId);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<KnowledgeDocumentResponse> findAll(
            final KnowledgeSourceType sourceType,
            final String vendorId,
            final String sku,
            final int page,
            final int size) {
        if (page < 0) {
            throw new InvalidRequestException("Page index must not be negative");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new InvalidRequestException("Page size must be between 1 and " + MAX_PAGE_SIZE);
        }
        final String normalizedVendorId = normalizeOptional("Vendor id", vendorId);
        final String normalizedSku = normalizeOptional("SKU", sku);

        final PageRequest pageRequest = PageRequest.of(
                page, size, Sort.by(Sort.Order.desc("createdAt"), Sort.Order.asc("id")));
        final Specification<KnowledgeDocument> spec = (root, query, cb) -> {
            final List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.isFalse(root.get("deleted")));
            if (sourceType != null) {
                predicates.add(cb.equal(root.get("sourceType"), sourceType));
            }
            if (normalizedVendorId != null) {
                predicates.add(cb.equal(root.get("vendorId"), normalizedVendorId));
            }
            if (normalizedSku != null) {
                predicates.add(cb.equal(root.get("sku"), normalizedSku));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        final Page<KnowledgeDocument> documents = knowledgeDocumentRepository.findAll(spec, pageRequest);
        final Map<String, Long> chunkCounts = loadChunkCounts(documents.getContent());
        return PageResponse.of(documents.map(doc ->
                knowledgeDocumentMapper.toResponse(doc, chunkCounts.getOrDefault(doc.getId(), 0L))));
    }

    @Override
    @Transactional(readOnly = true)
    public KnowledgeDocumentResponse findById(final String id) {
        if (id == null || id.isBlank()) {
            throw new InvalidRequestException("Knowledge document id is required");
        }
        final KnowledgeDocument document = knowledgeDocumentRepository.findByIdAndDeletedFalse(id)
                .orElseThrow(() -> new EntityNotFoundException("Knowledge document not found"));
        final long chunkCount = knowledgeChunkRepository.countActiveByDocumentId(id);
        return knowledgeDocumentMapper.toResponse(document, chunkCount);
    }

    @Override
    @Transactional
    public void delete(final String id) {
        if (id == null || id.isBlank()) {
            throw new InvalidRequestException("Knowledge document id is required");
        }
        final KnowledgeDocument document = knowledgeDocumentRepository.findByIdAndDeletedFalseForUpdate(id)
                .orElseThrow(() -> new EntityNotFoundException("Knowledge document not found"));
        vectorStoreRepository.deleteActiveDocumentChunks(id);
        knowledgeDocumentRepository.delete(document);
    }

    @Override
    public KnowledgeDocumentResponse reingest(final String id) {
        if (id == null || id.isBlank()) {
            throw new InvalidRequestException("Knowledge document id is required");
        }
        final KnowledgeDocument document = knowledgeDocumentRepository.findByIdAndDeletedFalse(id)
                .orElseThrow(() -> new EntityNotFoundException("Knowledge document not found"));

        try {
            switch (document.getSourceType()) {
                case CONTRACT -> reingestContract(document);
                case VENDOR_CATALOG -> reingestVendorCatalog(document);
                case PURCHASE_ORDER_PRICE -> reingestPurchaseOrder(document);
                case STOCK_REPORT -> reingestStockReport(document);
                case NEGOTIATION_TRANSCRIPT -> throw new ConflictException(
                        "Negotiation transcript re-ingestion is not available until P7-T1");
            }
        } catch (final EmbeddingGenerationException | InvalidRequestException ex) {
            log.warn("Re-ingestion failed for document {}", id, ex);
        } catch (final SourceSnapshotSupersededException ex) {
            throw new ConflictException("Source changed during re-ingestion; please retry");
        }

        return findById(id);
    }

    @Override
    public KnowledgeReindexResponse reindex(final KnowledgeReindexRequest request) {
        final KnowledgeSourceType sourceType = request == null ? null : request.getSourceType();
        if (sourceType == KnowledgeSourceType.NEGOTIATION_TRANSCRIPT) {
            throw new InvalidRequestException(
                    "Negotiation transcripts are not available until P7-T1");
        }

        final ReindexCounters counters = new ReindexCounters();
        if (sourceType == null || sourceType == KnowledgeSourceType.VENDOR_CATALOG) {
            reindexVendorCatalogs(counters);
        }
        if (sourceType == null || sourceType == KnowledgeSourceType.PURCHASE_ORDER_PRICE) {
            reindexPurchaseOrders(counters);
        }
        if (sourceType == null || sourceType == KnowledgeSourceType.STOCK_REPORT) {
            reindexStockReports(counters);
        }
        if (sourceType == null || sourceType == KnowledgeSourceType.CONTRACT) {
            reindexContracts(counters);
        }

        return KnowledgeReindexResponse.builder()
                .sourceType(sourceType)
                .processedCount(counters.processed)
                .readyCount(counters.ready)
                .failedCount(counters.failed)
                .skippedCount(counters.skipped)
                .deletedCount(counters.deleted)
                .build();
    }

    private String prepareContractDocument(
            final String sourceRefId,
            final String vendorId,
            final String sku,
            final LocalDate docDate,
            final String title,
            final ValidatedUpload upload) {
        final Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("sourceType", KnowledgeSourceType.CONTRACT.name());
        metadata.put("sourceRefId", sourceRefId);
        metadata.put("filename", upload.originalFilename());
        metadata.put("detectedContentType", upload.detectedContentType());

        try {
            return requiresNewTransactions.execute(status -> {
                final KnowledgeDocument existing = knowledgeDocumentRepository
                        .findBySourceTypeAndSourceRefIdAndDeletedFalseForUpdate(
                                KnowledgeSourceType.CONTRACT, sourceRefId)
                        .orElse(null);
                if (existing != null) {
                    final boolean chunkMetadataChanged = !Objects.equals(existing.getVendorId(), vendorId)
                            || !Objects.equals(existing.getSku(), sku)
                            || !Objects.equals(existing.getDocDate(), docDate);
                    existing.setVendorId(vendorId);
                    existing.setSku(sku);
                    existing.setDocDate(docDate);
                    existing.setTitle(title);
                    existing.setMetadata(objectMapper.valueToTree(metadata));
                    if (chunkMetadataChanged) {
                        // Force chunk re-creation when indexed metadata changed while preserving old chunks until commit.
                        existing.setStatus(KnowledgeDocumentStatus.PROCESSING);
                        existing.setContentHash(null);
                        existing.setError(null);
                    }
                    return knowledgeDocumentRepository.saveAndFlush(existing).getId();
                }

                final KnowledgeDocument created = KnowledgeDocument.builder()
                        .sourceType(KnowledgeSourceType.CONTRACT)
                        .sourceRefId(sourceRefId)
                        .vendorId(vendorId)
                        .sku(sku)
                        .docDate(docDate)
                        .title(title)
                        .status(KnowledgeDocumentStatus.PROCESSING)
                        .metadata(objectMapper.valueToTree(metadata))
                        .build();
                return knowledgeDocumentRepository.saveAndFlush(created).getId();
            });
        } catch (final DataIntegrityViolationException race) {
            throw new ConflictException("A contract document with the same source reference was created concurrently");
        }
    }

    private void reingestContract(final KnowledgeDocument document) {
        final String content = document.getContent();
        if (content == null || content.isBlank()) {
            throw new ConflictException("Contract has no stored content to re-ingest; please re-upload the file");
        }
        final List<ChunkResult> chunks = sectionChunker.chunk(
                content, document.getVendorId(), document.getSku(), document.getDocDate());
        knowledgeIngestionService.ingestPreparedDocument(document.getId(), content, chunks);
    }

    private void reingestVendorCatalog(final KnowledgeDocument document) {
        final KnowledgeSourceSnapshot snapshot;
        try {
            snapshot = loadVendorSnapshotWithRetry(document.getSourceRefId());
        } catch (final ResourceNotFoundException missing) {
            sourceDocumentLifecycle.softDelete(KnowledgeSourceType.VENDOR_CATALOG, document.getSourceRefId());
            throw new EntityNotFoundException("Vendor source no longer exists");
        }
        if (snapshot.chunks().isEmpty()) {
            sourceDocumentLifecycle.softDeleteIfSnapshotCurrent(snapshot);
            throw new EntityNotFoundException("Vendor catalog source has no entries");
        }
        knowledgeIngestionService.ingestSourceSnapshot(document.getId(), snapshot);
    }

    private void reingestPurchaseOrder(final KnowledgeDocument document) {
        final KnowledgeSourceSnapshot snapshot = loadPurchaseOrderSnapshotWithRetry(document.getSourceRefId());
        if (snapshot.chunks().isEmpty()) {
            sourceDocumentLifecycle.softDeleteIfSnapshotCurrent(snapshot);
            throw new EntityNotFoundException("Purchase order source has no lines");
        }
        knowledgeIngestionService.ingestSourceSnapshot(document.getId(), snapshot);
    }

    private void reingestStockReport(final KnowledgeDocument document) {
        final String sourceRefId = document.getSourceRefId();
        final int separator = sourceRefId == null ? -1 : sourceRefId.lastIndexOf(':');
        if (separator <= 0 || separator == sourceRefId.length() - 1) {
            throw new InvalidRequestException("Stock report source reference is invalid");
        }
        final String productId = sourceRefId.substring(0, separator);
        final StockReportPeriod period;
        try {
            period = StockReportPeriod.fromKey(sourceRefId.substring(separator + 1));
        } catch (final RuntimeException invalidPeriod) {
            throw new InvalidRequestException("Stock report period key is invalid");
        }
        final KnowledgeSourceSnapshot snapshot;
        try {
            snapshot = sourceSnapshotService.loadStockReport(productId, period);
        } catch (final ResourceNotFoundException missing) {
            sourceDocumentLifecycle.softDelete(KnowledgeSourceType.STOCK_REPORT, sourceRefId);
            throw new EntityNotFoundException("Stock report product no longer exists");
        }
        knowledgeIngestionService.ingestSourceSnapshot(document.getId(), snapshot);
    }

    private void reindexVendorCatalogs(final ReindexCounters counters) {
        String afterId = null;
        List<String> vendorIds;
        do {
            vendorIds = vendorRepository.findNonDeletedIdsAfter(afterId, BATCH_SIZE);
            for (final String vendorId : vendorIds) {
                counters.processed++;
                try {
                    final KnowledgeSourceSnapshot snapshot = loadVendorSnapshotWithRetry(vendorId);
                    if (snapshot.chunks().isEmpty()) {
                        sourceDocumentLifecycle.softDeleteIfSnapshotCurrent(snapshot);
                        counters.deleted++;
                        continue;
                    }
                    final String documentId = sourceDocumentLifecycle.findOrCreate(snapshot);
                    knowledgeIngestionService.ingestSourceSnapshot(documentId, snapshot);
                    counters.ready++;
                } catch (final ResourceNotFoundException missing) {
                    sourceDocumentLifecycle.softDelete(KnowledgeSourceType.VENDOR_CATALOG, vendorId);
                    counters.deleted++;
                } catch (final RuntimeException ex) {
                    counters.failed++;
                    log.error("Reindex failed for vendor catalog {}", vendorId, ex);
                }
            }
            if (!vendorIds.isEmpty()) {
                afterId = vendorIds.getLast();
            }
        } while (vendorIds.size() == BATCH_SIZE);
    }

    private void reindexPurchaseOrders(final ReindexCounters counters) {
        String afterId = null;
        List<String> orderIds;
        do {
            orderIds = purchaseOrderRepository.findFinalizedIdsAfter(afterId, BATCH_SIZE);
            for (final String orderId : orderIds) {
                counters.processed++;
                try {
                    final KnowledgeSourceSnapshot snapshot = loadPurchaseOrderSnapshotWithRetry(orderId);
                    if (snapshot.chunks().isEmpty()) {
                        sourceDocumentLifecycle.softDeleteIfSnapshotCurrent(snapshot);
                        counters.deleted++;
                        continue;
                    }
                    final String documentId = sourceDocumentLifecycle.findOrCreate(snapshot);
                    knowledgeIngestionService.ingestSourceSnapshot(documentId, snapshot);
                    counters.ready++;
                } catch (final RuntimeException ex) {
                    counters.failed++;
                    log.error("Reindex failed for purchase order {}", orderId, ex);
                }
            }
            if (!orderIds.isEmpty()) {
                afterId = orderIds.getLast();
            }
        } while (orderIds.size() == BATCH_SIZE);
    }

    private void reindexStockReports(final ReindexCounters counters) {
        final StockReportPeriod period = StockReportPeriod.currentUtcWeek();
        String afterProductId = null;
        List<String> productIds;
        do {
            productIds = productRepository.findNonDeletedIdsAfter(afterProductId, BATCH_SIZE);
            for (final String productId : productIds) {
                counters.processed++;
                final String sourceRef = period.sourceReference(productId);
                try {
                    final KnowledgeSourceSnapshot snapshot = sourceSnapshotService.loadStockReport(productId, period);
                    final String documentId = sourceDocumentLifecycle.findOrCreate(snapshot);
                    knowledgeIngestionService.ingestSourceSnapshot(documentId, snapshot);
                    counters.ready++;
                } catch (final ResourceNotFoundException missing) {
                    sourceDocumentLifecycle.softDelete(KnowledgeSourceType.STOCK_REPORT, sourceRef);
                    counters.deleted++;
                } catch (final RuntimeException ex) {
                    counters.failed++;
                    log.error("Reindex failed for stock report product {}", productId, ex);
                }
            }
            if (!productIds.isEmpty()) {
                afterProductId = productIds.getLast();
            }
        } while (productIds.size() == BATCH_SIZE);

        final String periodSuffix = ":" + period.key();
        String afterDocId = null;
        List<KnowledgeDocumentSourceRefRow> orphanedRows;
        do {
            orphanedRows = knowledgeDocumentRepository.findOrphanedStockReportRowsAfter(
                    periodSuffix, afterDocId, BATCH_SIZE);
            for (final KnowledgeDocumentSourceRefRow row : orphanedRows) {
                counters.processed++;
                try {
                    sourceDocumentLifecycle.softDelete(KnowledgeSourceType.STOCK_REPORT, row.getSourceRefId());
                    counters.deleted++;
                } catch (final RuntimeException ex) {
                    counters.failed++;
                    log.error("Failed to soft-delete orphaned stock report document {}", row.getId(), ex);
                }
            }
            if (!orphanedRows.isEmpty()) {
                afterDocId = orphanedRows.getLast().getId();
            }
        } while (orphanedRows.size() == BATCH_SIZE);
    }

    private void reindexContracts(final ReindexCounters counters) {
        String afterDocId = null;
        List<String> documentIds;
        do {
            documentIds = knowledgeDocumentRepository.findActiveIdsBySourceTypeAfter(
                    KnowledgeSourceType.CONTRACT.name(), afterDocId, BATCH_SIZE);
            for (final String documentId : documentIds) {
                counters.processed++;
                try {
                    final KnowledgeDocument document = knowledgeDocumentRepository.findByIdAndDeletedFalse(documentId)
                            .orElse(null);
                    if (document == null || document.getContent() == null || document.getContent().isBlank()) {
                        counters.skipped++;
                        continue;
                    }
                    reingestContract(document);
                    counters.ready++;
                } catch (final RuntimeException ex) {
                    counters.failed++;
                    log.error("Reindex failed for contract document {}", documentId, ex);
                }
            }
            if (!documentIds.isEmpty()) {
                afterDocId = documentIds.getLast();
            }
        } while (documentIds.size() == BATCH_SIZE);
    }

    private KnowledgeSourceSnapshot loadVendorSnapshotWithRetry(final String vendorId) {
        SourceSnapshotSupersededException last = null;
        for (int attempt = 0; attempt < SNAPSHOT_RETRIES; attempt++) {
            try {
                return sourceSnapshotService.loadVendorCatalog(vendorId);
            } catch (final SourceSnapshotSupersededException stale) {
                last = stale;
            }
        }
        throw last == null ? new SourceSnapshotSupersededException() : last;
    }

    private KnowledgeSourceSnapshot loadPurchaseOrderSnapshotWithRetry(final String purchaseOrderId) {
        SourceSnapshotSupersededException last = null;
        for (int attempt = 0; attempt < SNAPSHOT_RETRIES; attempt++) {
            try {
                return sourceSnapshotService.loadPurchaseOrder(purchaseOrderId);
            } catch (final SourceSnapshotSupersededException stale) {
                last = stale;
            }
        }
        throw last == null ? new SourceSnapshotSupersededException() : last;
    }

    private Map<String, Long> loadChunkCounts(final List<KnowledgeDocument> documents) {
        if (documents.isEmpty()) {
            return Map.of();
        }
        final List<String> ids = documents.stream().map(KnowledgeDocument::getId).toList();
        final Map<String, Long> counts = new HashMap<>();
        for (final Object[] row : knowledgeChunkRepository.countActiveByDocumentIds(ids)) {
            counts.put((String) row[0], ((Number) row[1]).longValue());
        }
        return counts;
    }

    private String normalizeOptional(final String field, final String value) {
        if (value == null) {
            return null;
        }
        final String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            throw new InvalidRequestException(field + " must not be blank when supplied");
        }
        return trimmed;
    }

    private String resolveTitle(final String suppliedTitle, final String fallbackFilename) {
        final String candidate = suppliedTitle == null ? fallbackFilename : suppliedTitle.trim();
        if (candidate.isEmpty()) {
            throw new InvalidRequestException("Title must not be blank when supplied");
        }
        return candidate.length() <= MAX_TITLE_LENGTH ? candidate : candidate.substring(0, MAX_TITLE_LENGTH);
    }

    private String resolveSourceRefId(final String suppliedSourceRefId) {
        if (suppliedSourceRefId == null) {
            return UUID.randomUUID().toString();
        }
        final String trimmed = suppliedSourceRefId.trim();
        if (trimmed.isEmpty()) {
            throw new InvalidRequestException("Source reference id must not be blank when supplied");
        }
        if (trimmed.length() > MAX_SOURCE_REF_LENGTH) {
            throw new InvalidRequestException("Source reference id must not exceed " + MAX_SOURCE_REF_LENGTH + " characters");
        }
        return trimmed;
    }

    private static final class ReindexCounters {
        int processed;
        int ready;
        int failed;
        int skipped;
        int deleted;
    }
}
