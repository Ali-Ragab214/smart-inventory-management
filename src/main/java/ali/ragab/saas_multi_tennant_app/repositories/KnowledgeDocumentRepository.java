package ali.ragab.saas_multi_tennant_app.repositories;

import ali.ragab.saas_multi_tennant_app.agents.rag.KnowledgeDocumentStatus;
import ali.ragab.saas_multi_tennant_app.agents.rag.KnowledgeSourceType;
import ali.ragab.saas_multi_tennant_app.entities.KnowledgeDocument;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface KnowledgeDocumentRepository
        extends JpaRepository<KnowledgeDocument, String>, JpaSpecificationExecutor<KnowledgeDocument> {

    Optional<KnowledgeDocument> findByIdAndDeletedFalse(String id);

    Optional<KnowledgeDocument> findBySourceTypeAndSourceRefIdAndDeletedFalse(
            KnowledgeSourceType sourceType, String sourceRefId);

    Page<KnowledgeDocument> findAllByDeletedFalse(Pageable pageable);

    Page<KnowledgeDocument> findAllByStatusAndDeletedFalse(KnowledgeDocumentStatus status, Pageable pageable);
}
