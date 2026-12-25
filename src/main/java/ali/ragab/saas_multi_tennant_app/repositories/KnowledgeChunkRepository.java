package ali.ragab.saas_multi_tennant_app.repositories;

import ali.ragab.saas_multi_tennant_app.entities.KnowledgeChunk;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;
import java.util.List;

public interface KnowledgeChunkRepository extends Repository<KnowledgeChunk, String> {

    @Query("""
            SELECT c FROM KnowledgeChunk c
            JOIN c.document d
            WHERE d.id = :documentId
              AND d.deleted = false
            ORDER BY c.chunkIndex ASC
            """)
    List<KnowledgeChunk> findActiveByDocumentIdOrderByChunkIndexAsc(@Param("documentId") String documentId);

    @Query("""
            SELECT COUNT(c) FROM KnowledgeChunk c
            JOIN c.document d
            WHERE d.id = :documentId
              AND d.deleted = false
            """)
    long countActiveByDocumentId(@Param("documentId") String documentId);

    @Query("""
            SELECT c.document.id, COUNT(c) FROM KnowledgeChunk c
            JOIN c.document d
            WHERE d.id IN :documentIds
              AND d.deleted = false
            GROUP BY c.document.id
            """)
    List<Object[]> countActiveByDocumentIds(@Param("documentIds") List<String> documentIds);

    @Query("""
            SELECT c FROM KnowledgeChunk c
            JOIN FETCH c.document d
            WHERE c.id IN :chunkIds
              AND d.deleted = false
            """)
    List<KnowledgeChunk> findActiveByIdsWithDocument(@Param("chunkIds") List<String> chunkIds);
}
