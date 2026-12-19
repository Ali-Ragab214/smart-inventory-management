package ali.ragab.saas_multi_tennant_app.services.impl;

import ali.ragab.saas_multi_tennant_app.agents.rag.EmbeddingGenerationException;
import ali.ragab.saas_multi_tennant_app.agents.rag.KnowledgeDocumentStatus;
import ali.ragab.saas_multi_tennant_app.agents.rag.KnowledgeIngestionService;
import ali.ragab.saas_multi_tennant_app.agents.rag.KnowledgeSourceDocumentLifecycleService;
import ali.ragab.saas_multi_tennant_app.agents.rag.KnowledgeSourceSnapshot;
import ali.ragab.saas_multi_tennant_app.agents.rag.KnowledgeSourceSnapshotService;
import ali.ragab.saas_multi_tennant_app.agents.rag.KnowledgeSourceType;
import ali.ragab.saas_multi_tennant_app.agents.rag.VectorStoreRepository;
import ali.ragab.saas_multi_tennant_app.agents.rag.ingest.ChunkResult;
import ali.ragab.saas_multi_tennant_app.agents.rag.ingest.SectionChunker;
import ali.ragab.saas_multi_tennant_app.agents.rag.ingest.UploadFileType;
import ali.ragab.saas_multi_tennant_app.agents.rag.ingest.UploadFileValidator;
import ali.ragab.saas_multi_tennant_app.agents.rag.ingest.ValidatedUpload;
import ali.ragab.saas_multi_tennant_app.common.PageResponse;
import ali.ragab.saas_multi_tennant_app.entities.KnowledgeDocument;
import ali.ragab.saas_multi_tennant_app.entities.Vendor;
import ali.ragab.saas_multi_tennant_app.exceptions.ConflictException;
import ali.ragab.saas_multi_tennant_app.exceptions.InvalidRequestException;
import ali.ragab.saas_multi_tennant_app.mappers.KnowledgeDocumentMapper;
import ali.ragab.saas_multi_tennant_app.repositories.KnowledgeChunkRepository;
import ali.ragab.saas_multi_tennant_app.repositories.KnowledgeDocumentRepository;
import ali.ragab.saas_multi_tennant_app.repositories.ProductRepository;
import ali.ragab.saas_multi_tennant_app.repositories.PurchaseOrderRepository;
import ali.ragab.saas_multi_tennant_app.repositories.VendorRepository;
import ali.ragab.saas_multi_tennant_app.requests.KnowledgeReindexRequest;
import ali.ragab.saas_multi_tennant_app.requests.KnowledgeUploadRequest;
import ali.ragab.saas_multi_tennant_app.responses.KnowledgeDocumentResponse;
import ali.ragab.saas_multi_tennant_app.responses.KnowledgeReindexResponse;
import jakarta.persistence.EntityNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class KnowledgeDocumentServiceImplTest {

    private KnowledgeDocumentRepository documentRepository;
    private KnowledgeChunkRepository chunkRepository;
    private VendorRepository vendorRepository;
    private ProductRepository productRepository;
    private PurchaseOrderRepository purchaseOrderRepository;
    private UploadFileValidator uploadFileValidator;
    private SectionChunker sectionChunker;
    private KnowledgeIngestionService ingestionService;
    private KnowledgeSourceSnapshotService snapshotService;
    private KnowledgeSourceDocumentLifecycleService documentLifecycle;
    private VectorStoreRepository vectorStoreRepository;
    private KnowledgeDocumentServiceImpl service;

    @BeforeEach
    void setUp() {
        documentRepository = mock(KnowledgeDocumentRepository.class);
        chunkRepository = mock(KnowledgeChunkRepository.class);
        vendorRepository = mock(VendorRepository.class);
        productRepository = mock(ProductRepository.class);
        purchaseOrderRepository = mock(PurchaseOrderRepository.class);
        uploadFileValidator = mock(UploadFileValidator.class);
        sectionChunker = mock(SectionChunker.class);
        ingestionService = mock(KnowledgeIngestionService.class);
        snapshotService = mock(KnowledgeSourceSnapshotService.class);
        documentLifecycle = mock(KnowledgeSourceDocumentLifecycleService.class);
        vectorStoreRepository = mock(VectorStoreRepository.class);
        final PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
        when(txManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());

        service = new KnowledgeDocumentServiceImpl(
                documentRepository, chunkRepository, vendorRepository, productRepository,
                purchaseOrderRepository, uploadFileValidator, sectionChunker, ingestionService,
                snapshotService, documentLifecycle, vectorStoreRepository, new KnowledgeDocumentMapper(),
                new ObjectMapper(), txManager);
    }

    @Test
    @DisplayName("Upload validates contract, persists document, runs ingestion, and returns response")
    void uploadContractSucceeds() {
        final MockMultipartFile file = new MockMultipartFile(
                "file", "msa.txt", "text/plain", "Contract terms".getBytes(StandardCharsets.UTF_8));
        final ValidatedUpload validated = new ValidatedUpload(file, "msa.txt", UploadFileType.TXT, "text/plain");
        when(uploadFileValidator.validate(file)).thenReturn(validated);
        when(vendorRepository.findByIdAndDeletedFalse("v-1")).thenReturn(Optional.of(Vendor.builder().id("v-1").build()));
        when(documentRepository.findBySourceTypeAndSourceRefIdAndDeletedFalseForUpdate(
                KnowledgeSourceType.CONTRACT, "MSA-1")).thenReturn(Optional.empty());
        when(documentRepository.saveAndFlush(any(KnowledgeDocument.class))).thenAnswer(inv -> {
            final KnowledgeDocument doc = inv.getArgument(0);
            doc.setId("doc-1");
            return doc;
        });
        final KnowledgeDocument ready = KnowledgeDocument.builder()
                .id("doc-1").sourceType(KnowledgeSourceType.CONTRACT).sourceRefId("MSA-1")
                .vendorId("v-1").sku("SKU-1").title("MSA 2026").status(KnowledgeDocumentStatus.READY).build();
        when(documentRepository.findByIdAndDeletedFalse("doc-1")).thenReturn(Optional.of(ready));
        when(chunkRepository.countActiveByDocumentId("doc-1")).thenReturn(2L);

        final KnowledgeDocumentResponse response = service.upload(KnowledgeUploadRequest.builder()
                .file(file).sourceType(KnowledgeSourceType.CONTRACT).vendorId("v-1")
                .sku("SKU-1").docDate(LocalDate.of(2026, 1, 1)).title("MSA 2026").sourceRefId("MSA-1").build());

        verify(ingestionService).ingestContract("doc-1", validated);
        assertEquals("doc-1", response.getId());
        assertEquals(KnowledgeDocumentStatus.READY, response.getStatus());
        assertEquals(2L, response.getChunkCount());
    }

    @Test
    @DisplayName("Upload rejects non-CONTRACT source types")
    void uploadRejectsNonContractSourceType() {
        final MockMultipartFile file = new MockMultipartFile(
                "file", "msa.txt", "text/plain", "Contract terms".getBytes(StandardCharsets.UTF_8));

        assertThrows(InvalidRequestException.class, () -> service.upload(KnowledgeUploadRequest.builder()
                .file(file).sourceType(KnowledgeSourceType.VENDOR_CATALOG).build()));
        verifyNoInteractions(uploadFileValidator, documentRepository, ingestionService);
    }

    @Test
    @DisplayName("Upload rejects unknown vendorId before creating document")
    void uploadRejectsUnknownVendor() {
        final MockMultipartFile file = new MockMultipartFile(
                "file", "msa.txt", "text/plain", "Contract terms".getBytes(StandardCharsets.UTF_8));
        when(uploadFileValidator.validate(file))
                .thenReturn(new ValidatedUpload(file, "msa.txt", UploadFileType.TXT, "text/plain"));
        when(vendorRepository.findByIdAndDeletedFalse("missing")).thenReturn(Optional.empty());

        assertThrows(EntityNotFoundException.class, () -> service.upload(KnowledgeUploadRequest.builder()
                .file(file).sourceType(KnowledgeSourceType.CONTRACT).vendorId("missing").build()));
        verifyNoInteractions(ingestionService);
    }

    @Test
    @DisplayName("Upload returns FAILED document status when embedding provider fails")
    void uploadReturnsFailedStatusOnEmbeddingFailure() {
        final MockMultipartFile file = new MockMultipartFile(
                "file", "msa.txt", "text/plain", "Contract terms".getBytes(StandardCharsets.UTF_8));
        final ValidatedUpload validated = new ValidatedUpload(file, "msa.txt", UploadFileType.TXT, "text/plain");
        when(uploadFileValidator.validate(file)).thenReturn(validated);
        when(documentRepository.findBySourceTypeAndSourceRefIdAndDeletedFalseForUpdate(
                eq(KnowledgeSourceType.CONTRACT), any())).thenReturn(Optional.empty());
        when(documentRepository.saveAndFlush(any(KnowledgeDocument.class))).thenAnswer(inv -> {
            final KnowledgeDocument doc = inv.getArgument(0);
            doc.setId("doc-fail");
            return doc;
        });
        doThrow(new EmbeddingGenerationException("Embedding generation failed"))
                .when(ingestionService).ingestContract("doc-fail", validated);
        when(documentRepository.findByIdAndDeletedFalse("doc-fail")).thenReturn(Optional.of(
                KnowledgeDocument.builder().id("doc-fail").sourceType(KnowledgeSourceType.CONTRACT)
                        .sourceRefId("ref-1").title("msa.txt").status(KnowledgeDocumentStatus.FAILED)
                        .error("Embedding generation failed").build()));
        when(chunkRepository.countActiveByDocumentId("doc-fail")).thenReturn(0L);

        final KnowledgeDocumentResponse response = service.upload(KnowledgeUploadRequest.builder()
                .file(file).sourceType(KnowledgeSourceType.CONTRACT).build());

        assertEquals(KnowledgeDocumentStatus.FAILED, response.getStatus());
        assertEquals("Embedding generation failed", response.getError());
    }

    @Test
    @DisplayName("List uses grouped chunk count query and rejects invalid pagination")
    void findAllLoadsGroupedChunkCounts() {
        final KnowledgeDocument doc1 = KnowledgeDocument.builder()
                .id("doc-1").sourceType(KnowledgeSourceType.CONTRACT).sourceRefId("r-1").title("Doc 1")
                .status(KnowledgeDocumentStatus.READY).build();
        when(documentRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(doc1)));
        when(chunkRepository.countActiveByDocumentIds(List.of("doc-1")))
                .thenReturn(Collections.singletonList(new Object[]{"doc-1", 4L}));

        final PageResponse<KnowledgeDocumentResponse> page = service.findAll(
                KnowledgeSourceType.CONTRACT, "v-1", "SKU-1", 0, 10);

        assertEquals(1, page.getContent().size());
        assertEquals(4L, page.getContent().getFirst().getChunkCount());
        assertThrows(InvalidRequestException.class, () -> service.findAll(null, null, null, -1, 10));
        assertThrows(InvalidRequestException.class, () -> service.findAll(null, null, null, 0, 101));
    }

    @Test
    @DisplayName("Delete removes chunks and soft-deletes the document")
    void deleteRemovesChunksAndSoftDeletesDocument() {
        final KnowledgeDocument doc = KnowledgeDocument.builder().id("doc-1").build();
        when(documentRepository.findByIdAndDeletedFalseForUpdate("doc-1")).thenReturn(Optional.of(doc));

        service.delete("doc-1");

        verify(vectorStoreRepository).deleteActiveDocumentChunks("doc-1");
        verify(documentRepository).delete(doc);
    }

    @Test
    @DisplayName("Reingest re-chunks contract from stored content and rejects missing content or transcripts")
    void reingestDispatchesAndValidates() {
        final KnowledgeDocument contract = KnowledgeDocument.builder()
                .id("doc-c").sourceType(KnowledgeSourceType.CONTRACT).sourceRefId("c-1")
                .content("1. Terms\nPay net 30.").vendorId("v-1").sku("SKU-1")
                .status(KnowledgeDocumentStatus.READY).build();
        final List<ChunkResult> chunks = List.of(new ChunkResult(
                "1. Terms\nPay net 30.", 0, 6, KnowledgeSourceType.CONTRACT, "v-1", "SKU-1", null));
        when(documentRepository.findByIdAndDeletedFalse("doc-c")).thenReturn(Optional.of(contract));
        when(sectionChunker.chunk("1. Terms\nPay net 30.", "v-1", "SKU-1", null)).thenReturn(chunks);
        when(chunkRepository.countActiveByDocumentId("doc-c")).thenReturn(1L);

        final KnowledgeDocumentResponse response = service.reingest("doc-c");
        verify(ingestionService).ingestPreparedDocument("doc-c", "1. Terms\nPay net 30.", chunks);
        assertEquals("doc-c", response.getId());

        final KnowledgeDocument emptyContract = KnowledgeDocument.builder()
                .id("doc-empty").sourceType(KnowledgeSourceType.CONTRACT).sourceRefId("c-2").content(null).build();
        when(documentRepository.findByIdAndDeletedFalse("doc-empty")).thenReturn(Optional.of(emptyContract));
        assertThrows(ConflictException.class, () -> service.reingest("doc-empty"));

        final KnowledgeDocument transcript = KnowledgeDocument.builder()
                .id("doc-tr").sourceType(KnowledgeSourceType.NEGOTIATION_TRANSCRIPT).sourceRefId("t-1").build();
        when(documentRepository.findByIdAndDeletedFalse("doc-tr")).thenReturn(Optional.of(transcript));
        assertThrows(ConflictException.class, () -> service.reingest("doc-tr"));
    }

    @Test
    @DisplayName("Reindex isolates per-source failures and rejects NEGOTIATION_TRANSCRIPT")
    void reindexIsolatesFailuresAndSummarizesCounts() {
        assertThrows(InvalidRequestException.class, () -> service.reindex(
                KnowledgeReindexRequest.builder().sourceType(KnowledgeSourceType.NEGOTIATION_TRANSCRIPT).build()));

        when(vendorRepository.findNonDeletedIdsAfter(eq(null), anyInt())).thenReturn(List.of("v-ok", "v-fail"));
        final ChunkResult chunk = new ChunkResult(
                "Vendor: Acme", 0, 3, KnowledgeSourceType.VENDOR_CATALOG, "v-ok", "SKU-1", null);
        final KnowledgeSourceSnapshot okSnapshot = new KnowledgeSourceSnapshot(
                KnowledgeSourceType.VENDOR_CATALOG, "v-ok", "Acme catalog", "v-ok", null,
                "Vendor: Acme", "fp-1", List.of(chunk));
        when(snapshotService.loadVendorCatalog("v-ok")).thenReturn(okSnapshot);
        when(documentLifecycle.findOrCreate(okSnapshot)).thenReturn("doc-v-ok");
        when(snapshotService.loadVendorCatalog("v-fail")).thenThrow(new RuntimeException("boom"));

        final KnowledgeReindexResponse summary = service.reindex(
                KnowledgeReindexRequest.builder().sourceType(KnowledgeSourceType.VENDOR_CATALOG).build());

        assertEquals(KnowledgeSourceType.VENDOR_CATALOG, summary.getSourceType());
        assertEquals(2, summary.getProcessedCount());
        assertEquals(1, summary.getReadyCount());
        assertEquals(1, summary.getFailedCount());
        assertEquals(0, summary.getDeletedCount());
        verify(ingestionService).ingestSourceSnapshot("doc-v-ok", okSnapshot);
    }
}
