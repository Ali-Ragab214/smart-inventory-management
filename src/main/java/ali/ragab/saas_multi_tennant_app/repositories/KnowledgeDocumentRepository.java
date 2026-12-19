package ali.ragab.saas_multi_tennant_app.repositories;

import ali.ragab.saas_multi_tennant_app.agents.rag.KnowledgeSourceType;
import ali.ragab.saas_multi_tennant_app.entities.KnowledgeDocument;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface KnowledgeDocumentRepository
        extends JpaRepository<KnowledgeDocument, String>, JpaSpecificationExecutor<KnowledgeDocument> {

    Optional<KnowledgeDocument> findByIdAndDeletedFalse(String id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT d FROM KnowledgeDocument d WHERE d.id = :id AND d.deleted = false")
    Optional<KnowledgeDocument> findByIdAndDeletedFalseForUpdate(@Param("id") String id);

    Optional<KnowledgeDocument> findBySourceTypeAndSourceRefIdAndDeletedFalse(
            KnowledgeSourceType sourceType, String sourceRefId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT d FROM KnowledgeDocument d WHERE d.sourceType = :sourceType AND d.sourceRefId = :sourceRefId AND d.deleted = false")
    Optional<KnowledgeDocument> findBySourceTypeAndSourceRefIdAndDeletedFalseForUpdate(
            @Param("sourceType") KnowledgeSourceType sourceType,
            @Param("sourceRefId") String sourceRefId);

    @Query(value = "SELECT kd.id AS \"id\", kd.source_ref_id AS \"sourceRefId\" "
            + "FROM knowledge_documents kd "
            + "WHERE kd.source_type = 'STOCK_REPORT' "
            + "AND kd.deleted = false "
            + "AND right(kd.source_ref_id, length(:periodSuffix)) = :periodSuffix "
            + "AND length(kd.source_ref_id) > length(:periodSuffix) "
            + "AND NOT EXISTS (SELECT 1 FROM products p "
            + "WHERE p.id = left(kd.source_ref_id, length(kd.source_ref_id) - length(:periodSuffix)) "
            + "AND p.deleted = false) "
            + "AND kd.id > COALESCE(:afterId, '') "
            + "ORDER BY kd.id LIMIT :batchSize", nativeQuery = true)
    List<KnowledgeDocumentSourceRefRow> findOrphanedStockReportRowsAfter(
            @Param("periodSuffix") String periodSuffix,
            @Param("afterId") String afterId,
            @Param("batchSize") int batchSize);

    @Query(value = "SELECT kd.id FROM knowledge_documents kd "
            + "WHERE kd.source_type = :sourceType "
            + "AND kd.deleted = false "
            + "AND kd.id > COALESCE(:afterId, '') "
            + "ORDER BY kd.id LIMIT :batchSize", nativeQuery = true)
    List<String> findActiveIdsBySourceTypeAfter(
            @Param("sourceType") String sourceType,
            @Param("afterId") String afterId,
            @Param("batchSize") int batchSize);

    interface KnowledgeDocumentSourceRefRow {
        String getId();
        String getSourceRefId();
    }
}
