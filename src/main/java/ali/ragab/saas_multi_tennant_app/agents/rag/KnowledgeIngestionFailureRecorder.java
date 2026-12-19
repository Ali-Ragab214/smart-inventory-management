package ali.ragab.saas_multi_tennant_app.agents.rag;

import ali.ragab.saas_multi_tennant_app.repositories.KnowledgeDocumentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Persists a failure only after the separate replacement transaction returns. */
@Service
@RequiredArgsConstructor
public class KnowledgeIngestionFailureRecorder {

    private final KnowledgeDocumentRepository knowledgeDocumentRepository;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean recordAttemptFailure(final KnowledgeIngestionAttempt attempt, final String error) {
        return knowledgeDocumentRepository.findByIdAndDeletedFalseForUpdate(attempt.documentId())
                .map(document -> {
                    if (!attempt.attemptId().equals(document.getIngestionAttemptId())
                            || document.getVersion() == null
                            || document.getVersion() != attempt.expectedVersion()
                            || document.getStatus() != KnowledgeDocumentStatus.PROCESSING) {
                        return false;
                    }
                    document.setStatus(KnowledgeDocumentStatus.FAILED);
                    document.setError(error);
                    return true;
                })
                .orElse(false);
    }
}
