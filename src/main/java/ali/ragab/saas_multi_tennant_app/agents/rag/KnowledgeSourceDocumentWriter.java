package ali.ragab.saas_multi_tennant_app.agents.rag;

import ali.ragab.saas_multi_tennant_app.entities.KnowledgeDocument;
import ali.ragab.saas_multi_tennant_app.repositories.KnowledgeDocumentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.util.Map;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class KnowledgeSourceDocumentWriter {

    private final KnowledgeDocumentRepository repository;
    private final ObjectMapper objectMapper;
    private final KnowledgeSourceSnapshotService sourceSnapshotService;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public String findOrCreate(final KnowledgeSourceSnapshot snapshot) {
        final KnowledgeDocument existing = repository
                .findBySourceTypeAndSourceRefIdAndDeletedFalseForUpdate(snapshot.sourceType(), snapshot.sourceRefId())
                .orElse(null);
        if (existing != null) {
            return existing.getId();
        }
        final KnowledgeDocument document = KnowledgeDocument.builder()
                .sourceType(snapshot.sourceType())
                .sourceRefId(snapshot.sourceRefId())
                .vendorId(snapshot.vendorId())
                .docDate(snapshot.documentDate())
                .title(snapshot.title())
                .status(KnowledgeDocumentStatus.PROCESSING)
                .metadata(objectMapper.valueToTree(Map.of(
                        "sourceType", snapshot.sourceType().name(),
                        "sourceRefId", snapshot.sourceRefId())))
                .build();
        return repository.saveAndFlush(document).getId();
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public Optional<String> findActiveId(final KnowledgeSourceType sourceType, final String sourceRefId) {
        return repository.findBySourceTypeAndSourceRefIdAndDeletedFalse(sourceType, sourceRefId)
                .map(KnowledgeDocument::getId);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void softDelete(final KnowledgeSourceType sourceType, final String sourceRefId) {
        repository.findBySourceTypeAndSourceRefIdAndDeletedFalseForUpdate(sourceType, sourceRefId)
                .ifPresent(repository::delete);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void softDeleteIfSnapshotCurrent(final KnowledgeSourceSnapshot snapshot) {
        if (snapshot == null || !snapshot.chunks().isEmpty()) {
            throw new IllegalArgumentException("Only an empty source snapshot can soft-delete its knowledge document");
        }
        sourceSnapshotService.requireCurrent(snapshot);
        repository.findBySourceTypeAndSourceRefIdAndDeletedFalseForUpdate(snapshot.sourceType(), snapshot.sourceRefId())
                .ifPresent(repository::delete);
    }
}
