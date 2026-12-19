package ali.ragab.saas_multi_tennant_app.agents.rag;

import ali.ragab.saas_multi_tennant_app.entities.KnowledgeDocument;
import ali.ragab.saas_multi_tennant_app.exceptions.ConflictException;
import ali.ragab.saas_multi_tennant_app.exceptions.InvalidRequestException;
import ali.ragab.saas_multi_tennant_app.exceptions.ResourceNotFoundException;
import ali.ragab.saas_multi_tennant_app.repositories.KnowledgeDocumentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/** Registers and resolves short-lived, durable ownership of document ingestion. */
@Service
@RequiredArgsConstructor
public class KnowledgeIngestionAttemptService {

    private final KnowledgeDocumentRepository knowledgeDocumentRepository;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public KnowledgeIngestionAttempt beginAttempt(
            final String documentId,
            final KnowledgeSourceType expectedSourceType) {
        if (documentId == null || documentId.isBlank()) {
            throw new InvalidRequestException("Knowledge document id is required");
        }
        if (expectedSourceType == null) {
            throw new InvalidRequestException("Knowledge source type is required");
        }

        final KnowledgeDocument document = lockActiveDocument(documentId);
        requireSourceType(document, expectedSourceType);
        final KnowledgeIngestionAttempt attempt = new KnowledgeIngestionAttempt(
                document.getId(),
                document.getSourceType(),
                UUID.randomUUID().toString(),
                0L,
                document.getStatus(),
                document.getContentHash(),
                document.getVendorId(),
                document.getSku(),
                document.getDocDate());

        document.setIngestionAttemptId(attempt.attemptId());
        document.setStatus(KnowledgeDocumentStatus.PROCESSING);
        document.setError(null);
        knowledgeDocumentRepository.saveAndFlush(document);

        return new KnowledgeIngestionAttempt(
                attempt.documentId(), attempt.sourceType(), attempt.attemptId(), requireVersion(document),
                attempt.startingStatus(), attempt.startingContentHash(), attempt.vendorId(), attempt.sku(),
                attempt.documentDate());
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean completeIfUnchanged(final KnowledgeIngestionAttempt attempt, final String contentHash) {
        if (contentHash == null || contentHash.isBlank()) {
            throw new InvalidRequestException("Knowledge content hash is required");
        }

        final KnowledgeDocument document = lockActiveDocument(attempt.documentId());
        requireCurrentAttempt(document, attempt);
        if (attempt.startingStatus() != KnowledgeDocumentStatus.READY
                || !contentHash.equals(attempt.startingContentHash())) {
            return false;
        }

        document.setStatus(KnowledgeDocumentStatus.READY);
        document.setError(null);
        knowledgeDocumentRepository.save(document);
        return true;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void abandonSupersededAttempt(final KnowledgeIngestionAttempt attempt) {
        final KnowledgeDocument document = knowledgeDocumentRepository
                .findByIdAndDeletedFalseForUpdate(attempt.documentId()).orElse(null);
        if (document == null || !attempt.attemptId().equals(document.getIngestionAttemptId())
                || requireVersion(document) != attempt.expectedVersion()
                || document.getStatus() != KnowledgeDocumentStatus.PROCESSING) {
            return;
        }
        document.setStatus(attempt.startingStatus() == KnowledgeDocumentStatus.READY
                ? KnowledgeDocumentStatus.READY : KnowledgeDocumentStatus.FAILED);
        document.setError(null);
        document.setIngestionAttemptId(null);
        knowledgeDocumentRepository.save(document);
    }

    KnowledgeDocument lockActiveDocument(final String documentId) {
        return knowledgeDocumentRepository.findByIdAndDeletedFalseForUpdate(documentId)
                .orElseThrow(() -> new ResourceNotFoundException("Knowledge document was not found"));
    }

    void requireCurrentAttempt(final KnowledgeDocument document, final KnowledgeIngestionAttempt attempt) {
        requireSourceType(document, attempt.sourceType());
        if (!attempt.attemptId().equals(document.getIngestionAttemptId())
                || requireVersion(document) != attempt.expectedVersion()
                || document.getStatus() != KnowledgeDocumentStatus.PROCESSING) {
            throw new ConflictException("Knowledge ingestion attempt was superseded");
        }
    }

    private void requireSourceType(final KnowledgeDocument document, final KnowledgeSourceType expectedSourceType) {
        if (document.getSourceType() != expectedSourceType) {
            throw new ConflictException("Knowledge document source type does not match the ingestion attempt");
        }
    }

    private long requireVersion(final KnowledgeDocument document) {
        if (document.getVersion() == null) {
            throw new IllegalStateException("Knowledge document version is missing");
        }
        return document.getVersion();
    }
}
