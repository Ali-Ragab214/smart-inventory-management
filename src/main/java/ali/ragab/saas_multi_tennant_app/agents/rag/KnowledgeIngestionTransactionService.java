package ali.ragab.saas_multi_tennant_app.agents.rag;

import ali.ragab.saas_multi_tennant_app.entities.KnowledgeDocument;
import ali.ragab.saas_multi_tennant_app.repositories.KnowledgeDocumentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.HashMap;
import java.util.ArrayList;
import java.util.Map;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.JsonNode;

/** Owns the short transaction containing vector replacement and READY state. */
@Service
@RequiredArgsConstructor
public class KnowledgeIngestionTransactionService {

    private final KnowledgeIngestionAttemptService attemptService;
    private final VectorStoreRepository vectorStoreRepository;
    private final KnowledgeSourceSnapshotService sourceSnapshotService;
    private final KnowledgeDocumentRepository knowledgeDocumentRepository;
    private final ObjectMapper objectMapper;

    @Transactional
    public void completeAttempt(
            final KnowledgeIngestionAttempt attempt,
            final String content,
            final String contentHash,
            final List<VectorChunkWrite> replacementChunks) {
        completeAttemptInternal(attempt, content, contentHash, replacementChunks, null);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void completeAttempt(
            final KnowledgeIngestionAttempt attempt,
            final String content,
            final String contentHash,
            final List<VectorChunkWrite> replacementChunks,
            final KnowledgeSourceSnapshot sourceSnapshot) {
        completeAttemptInternal(attempt, content, contentHash, replacementChunks, sourceSnapshot);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean completeSourceIfUnchanged(
            final KnowledgeIngestionAttempt attempt,
            final String contentHash,
            final KnowledgeSourceSnapshot sourceSnapshot) {
        if (sourceSnapshot.sourceType() != attempt.sourceType()) {
            throw new SourceSnapshotSupersededException();
        }
        sourceSnapshotService.requireCurrent(sourceSnapshot);
        final KnowledgeDocument document = attemptService.lockActiveDocument(attempt.documentId());
        attemptService.requireCurrentAttempt(document, attempt);
        if (document.getSourceType() != sourceSnapshot.sourceType()
                || !document.getSourceRefId().equals(sourceSnapshot.sourceRefId())) {
            throw new SourceSnapshotSupersededException();
        }
        final JsonNode storedFingerprint = document.getMetadata() == null
                ? null : document.getMetadata().get("sourceFingerprint");
        if (attempt.startingStatus() != KnowledgeDocumentStatus.READY
                || !contentHash.equals(attempt.startingContentHash())
                || storedFingerprint == null
                || !sourceSnapshot.fingerprint().equals(storedFingerprint.asText())) {
            return false;
        }
        applySnapshot(document, sourceSnapshot);
        document.setStatus(KnowledgeDocumentStatus.READY);
        document.setError(null);
        return true;
    }

    private void completeAttemptInternal(
            final KnowledgeIngestionAttempt attempt,
            final String content,
            final String contentHash,
            final List<VectorChunkWrite> replacementChunks,
            final KnowledgeSourceSnapshot sourceSnapshot) {
        if (!KnowledgeContentHash.sha256(content).equals(contentHash)) {
            throw new IllegalStateException("Knowledge content hash does not match the ingestion attempt");
        }
        if (sourceSnapshot != null) {
            if (sourceSnapshot.sourceType() != attempt.sourceType()) {
                throw new SourceSnapshotSupersededException();
            }
            sourceSnapshotService.requireCurrent(sourceSnapshot);
        }
        final KnowledgeDocument document = attemptService.lockActiveDocument(attempt.documentId());
        attemptService.requireCurrentAttempt(document, attempt);
        if (sourceSnapshot != null && !sourceSnapshot.sourceRefId().equals(document.getSourceRefId())) {
            throw new SourceSnapshotSupersededException();
        }

        if (sourceSnapshot != null) {
            applySnapshot(document, sourceSnapshot);
            knowledgeDocumentRepository.saveAndFlush(document);
        }
        vectorStoreRepository.replaceActiveDocumentChunks(
                attempt.documentId(), attempt.sourceType(), replacementChunks);
        document.setContent(content);
        document.setContentHash(contentHash);
        document.setError(null);
        document.setStatus(KnowledgeDocumentStatus.READY);
    }

    private void applySnapshot(final KnowledgeDocument document, final KnowledgeSourceSnapshot snapshot) {
        document.setTitle(snapshot.title());
        document.setVendorId(snapshot.vendorId());
        document.setDocDate(snapshot.documentDate());
        final Map<String, Object> metadata = new HashMap<>();
        metadata.put("sourceType", snapshot.sourceType().name());
        metadata.put("sourceRefId", snapshot.sourceRefId());
        metadata.put("sourceFingerprint", snapshot.fingerprint());
        final List<Map<String, Object>> chunkMetadata = new ArrayList<>(snapshot.chunks().size());
        snapshot.chunks().forEach(chunk -> {
            final Map<String, Object> item = new HashMap<>();
            item.put("sku", chunk.sku());
            item.put("documentDate", chunk.documentDate() == null ? null : chunk.documentDate().toString());
            chunkMetadata.add(item);
        });
        metadata.put("chunkMetadata", chunkMetadata);
        document.setMetadata(objectMapper.valueToTree(metadata));
    }
}
