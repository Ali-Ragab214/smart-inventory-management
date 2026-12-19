package ali.ragab.saas_multi_tennant_app.entities;

import ali.ragab.saas_multi_tennant_app.agents.rag.KnowledgeDocumentStatus;
import ali.ragab.saas_multi_tennant_app.agents.rag.KnowledgeSourceType;
import ali.ragab.saas_multi_tennant_app.common.AbstractEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.SQLDelete;
import org.hibernate.annotations.SQLRestriction;
import org.hibernate.type.SqlTypes;
import tools.jackson.databind.JsonNode;

import java.time.LocalDate;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@SuperBuilder
@Entity
@Table(name = "knowledge_documents")
@SQLDelete(sql = "UPDATE knowledge_documents SET deleted = true, version = version + 1 WHERE id = ? AND version = ?")
@SQLRestriction("deleted = false")
//this entity represents the base Document that is ingested into the system, it can be a PDF, Word document, or any other type of document. It contains metadata about the document and its content.
public class KnowledgeDocument extends AbstractEntity {

    @Enumerated(EnumType.STRING)
    @Column(name = "source_type", nullable = false, length = 50)
    private KnowledgeSourceType sourceType;

    @Column(name = "source_ref_id", nullable = false, length = 255)
    private String sourceRefId;

    @Column(name = "vendor_id", length = 36)
    private String vendorId;

    @Column(name = "sku", length = 255)
    private String sku;

    @Column(name = "title", nullable = false, length = 500)
    private String title;

    @Column(name = "content", columnDefinition = "TEXT")
    private String content;

    @Column(name = "content_hash", length = 64)
    private String contentHash;

    @Column(name = "doc_date")
    private LocalDate docDate;

    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private KnowledgeDocumentStatus status = KnowledgeDocumentStatus.PROCESSING;

    //we choose jsonb for metadata to allow for flexible and efficient storage of structured data, enabling us to store various attributes related to the document without requiring a rigid schema. This is particularly useful for documents that may have different sets of metadata fields, allowing for easy querying and indexing of the JSON data.
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "metadata", nullable = false, columnDefinition = "jsonb")
    private JsonNode metadata;

    @Column(name = "error", columnDefinition = "TEXT")
    private String error;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    @Column(name = "ingestion_attempt_id", length = 36)
    private String ingestionAttemptId;
}
