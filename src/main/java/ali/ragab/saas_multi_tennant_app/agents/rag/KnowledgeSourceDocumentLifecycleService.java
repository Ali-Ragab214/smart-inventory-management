package ali.ragab.saas_multi_tennant_app.agents.rag;

import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class KnowledgeSourceDocumentLifecycleService {

    private final KnowledgeSourceDocumentWriter writer;

    public String findOrCreate(final KnowledgeSourceSnapshot snapshot) {
        try {
            return writer.findOrCreate(snapshot);
        } catch (final DataIntegrityViolationException race) {
            return writer.findActiveId(snapshot.sourceType(), snapshot.sourceRefId()).orElseThrow(() -> race);
        }
    }

    public void softDelete(final KnowledgeSourceType type, final String sourceRefId) {
        writer.softDelete(type, sourceRefId);
    }

    public void softDeleteIfSnapshotCurrent(final KnowledgeSourceSnapshot snapshot) {
        writer.softDeleteIfSnapshotCurrent(snapshot);
    }
}
