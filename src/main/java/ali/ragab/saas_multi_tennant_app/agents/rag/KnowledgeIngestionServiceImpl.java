package ali.ragab.saas_multi_tennant_app.agents.rag;

import ali.ragab.saas_multi_tennant_app.agents.rag.ingest.ChunkResult;
import ali.ragab.saas_multi_tennant_app.agents.rag.ingest.SectionChunker;
import ali.ragab.saas_multi_tennant_app.agents.rag.ingest.TextExtractor;
import ali.ragab.saas_multi_tennant_app.agents.rag.ingest.TextNormalizer;
import ali.ragab.saas_multi_tennant_app.agents.rag.ingest.ValidatedUpload;
import ali.ragab.saas_multi_tennant_app.entities.KnowledgeDocument;
import ali.ragab.saas_multi_tennant_app.exceptions.BusinessException;
import ali.ragab.saas_multi_tennant_app.exceptions.InvalidRequestException;
import ali.ragab.saas_multi_tennant_app.exceptions.ResourceNotFoundException;
import ali.ragab.saas_multi_tennant_app.repositories.KnowledgeDocumentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
public class KnowledgeIngestionServiceImpl implements KnowledgeIngestionService {

    private final KnowledgeDocumentRepository knowledgeDocumentRepository;
    private final TextExtractor textExtractor;
    private final TextNormalizer textNormalizer;
    private final SectionChunker sectionChunker;
    private final ChunkEmbeddingGenerator chunkEmbeddingGenerator;
    private final KnowledgeIngestionAttemptService attemptService;
    private final KnowledgeIngestionTransactionService ingestionTransactionService;
    private final KnowledgeIngestionFailureRecorder failureRecorder;

    @Override
    public void ingestContract(final String documentId, final ValidatedUpload upload) {
        final KnowledgeDocument document = loadActiveDocument(documentId);
        requireSourceType(document, KnowledgeSourceType.CONTRACT);
        final KnowledgeIngestionAttempt attempt = attemptService.beginAttempt(documentId, document.getSourceType());

        try {
            final String extractedContent = normalizeContent(textExtractor.extract(upload));
            final String contentHash = KnowledgeContentHash.sha256(extractedContent);
            if (attemptService.completeIfUnchanged(attempt, contentHash)) {
                return;
            }
            final List<ChunkResult> chunks = sectionChunker.chunk(
                    extractedContent, attempt.vendorId(), attempt.sku(), attempt.documentDate());
            ingestPrepared(attempt, extractedContent, contentHash, chunks);
        } catch (final RuntimeException ex) {
            recordFailureAndRethrow(attempt, ex);
        }
    }

    @Override
    public void ingestPreparedDocument(
            final String documentId,
            final String content,
            final List<ChunkResult> chunks) {
        final KnowledgeDocument document = loadActiveDocument(documentId);
        final KnowledgeIngestionAttempt attempt = attemptService.beginAttempt(documentId, document.getSourceType());
        try {
            final String normalizedContent = normalizeContent(content);
            final String contentHash = KnowledgeContentHash.sha256(normalizedContent);
            if (attemptService.completeIfUnchanged(attempt, contentHash)) {
                return;
            }
            ingestPrepared(attempt, normalizedContent, contentHash, chunks);
        } catch (final RuntimeException ex) {
            recordFailureAndRethrow(attempt, ex);
        }
    }

    @Override
    public void ingestSourceSnapshot(final String documentId, final KnowledgeSourceSnapshot snapshot) {
        if (snapshot == null || snapshot.chunks().isEmpty()
                || snapshot.content() == null || snapshot.content().isBlank()) {
            throw new InvalidRequestException("Knowledge source snapshot must contain at least one chunk");
        }
        if (documentId == null || documentId.isBlank()) {
            throw new InvalidRequestException("Knowledge source document id is required");
        }
        final KnowledgeIngestionAttempt attempt = attemptService.beginAttempt(documentId, snapshot.sourceType());
        try {
            final String content = normalizeContent(snapshot.content());
            final String contentHash = KnowledgeContentHash.sha256(content);
            if (ingestionTransactionService.completeSourceIfUnchanged(attempt, contentHash, snapshot)) {
                return;
            }
            final List<VectorChunkWrite> writes = new ArrayList<>(snapshot.chunks().size());
            for (final ChunkResult chunk : snapshot.chunks()) {
                if (chunk == null || chunk.chunkIndex() != writes.size()
                        || chunk.sourceType() != snapshot.sourceType()) {
                    throw new InvalidRequestException("Source chunks must have matching type and contiguous indexes");
                }
                writes.add(new VectorChunkWrite(documentId, chunk.chunkIndex(), chunk.content(),
                        chunk.tokenCount(), snapshot.sourceType(), chunkEmbeddingGenerator.generate(chunk.content())));
            }
            ingestionTransactionService.completeAttempt(attempt, content, contentHash, writes, snapshot);
        } catch (final SourceSnapshotSupersededException ex) {
            abandonSupersededAttempt(attempt, ex);
            throw ex;
        } catch (final RuntimeException ex) {
            recordFailureAndRethrow(attempt, ex);
        }
    }

    private void ingestPrepared(
            final KnowledgeIngestionAttempt attempt,
            final String content,
            final String contentHash,
            final List<ChunkResult> chunks) {
        if (content == null || content.isBlank()) {
            throw new InvalidRequestException("Knowledge document content must not be blank");
        }
        if (chunks == null || chunks.isEmpty()) {
            throw new InvalidRequestException("Knowledge document must produce at least one chunk");
        }

        final List<VectorChunkWrite> replacementChunks = new ArrayList<>(chunks.size());
        for (final ChunkResult chunk : chunks) {
            if (chunk == null) {
                throw new InvalidRequestException("Knowledge chunk is required");
            }
            if (chunk.chunkIndex() != replacementChunks.size()) {
                throw new InvalidRequestException("Knowledge chunk indexes must be contiguous and ordered from zero");
            }
            if (chunk.sourceType() != attempt.sourceType()) {
                throw new InvalidRequestException("Knowledge chunk source type does not match the document source type");
            }
            replacementChunks.add(new VectorChunkWrite(
                    attempt.documentId(),
                    chunk.chunkIndex(),
                    chunk.content(),
                    chunk.tokenCount(),
                    attempt.sourceType(),
                    chunkEmbeddingGenerator.generate(chunk.content())));
        }

        ingestionTransactionService.completeAttempt(attempt, content, contentHash, replacementChunks);
    }

    private KnowledgeDocument loadActiveDocument(final String documentId) {
        if (documentId == null || documentId.isBlank()) {
            throw new InvalidRequestException("Knowledge document id is required");
        }
        final KnowledgeDocument document = knowledgeDocumentRepository.findByIdAndDeletedFalse(documentId)
                .orElseThrow(() -> new ResourceNotFoundException("Knowledge document was not found"));
        validateDocument(document);
        return document;
    }

    private void validateDocument(final KnowledgeDocument document) {
        if (document.getSourceType() == null) {
            throw new IllegalStateException("Knowledge document source type is missing");
        }
        if (document.getSourceRefId() == null || document.getSourceRefId().isBlank()) {
            throw new IllegalStateException("Knowledge document source reference is missing");
        }
        if (document.getStatus() == null) {
            throw new IllegalStateException("Knowledge document status is missing");
        }
    }

    private void requireSourceType(final KnowledgeDocument document, final KnowledgeSourceType sourceType) {
        if (sourceType == null || document.getSourceType() != sourceType) {
            throw new InvalidRequestException("Knowledge chunk source type does not match the document source type");
        }
    }

    private String normalizeContent(final String content) {
        final String normalized = textNormalizer.normalize(content);
        if (normalized.isBlank()) {
            throw new InvalidRequestException("Knowledge document content must not be blank");
        }
        return normalized;
    }

    private void recordFailureAndRethrow(final KnowledgeIngestionAttempt attempt, final RuntimeException failure) {
        try {
            failureRecorder.recordAttemptFailure(attempt, safeFailureMessage(failure));
        } catch (final RuntimeException recordingFailure) {
            log.error("Unable to record failed knowledge ingestion for document {}", attempt.documentId(), recordingFailure);
        }
        throw failure;
    }

    private void abandonSupersededAttempt(
            final KnowledgeIngestionAttempt attempt, final SourceSnapshotSupersededException failure) {
        try {
            attemptService.abandonSupersededAttempt(attempt);
        } catch (final RuntimeException recordingFailure) {
            log.error("Unable to abandon superseded knowledge ingestion for document {}",
                    attempt.documentId(), recordingFailure);
            failure.addSuppressed(recordingFailure);
        }
    }

    private String safeFailureMessage(final RuntimeException failure) {
        if (failure instanceof BusinessException || failure instanceof IllegalStateException) {
            final String message = failure.getMessage();
            if (message != null && !message.isBlank()) {
                return message.length() <= 2_000 ? message : message.substring(0, 2_000);
            }
        }
        return "Knowledge ingestion failed";
    }
}
