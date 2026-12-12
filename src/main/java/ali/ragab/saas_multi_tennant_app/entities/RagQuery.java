package ali.ragab.saas_multi_tennant_app.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.annotation.CreatedBy;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;
import tools.jackson.databind.JsonNode;

import java.time.LocalDateTime;

@Getter
@AllArgsConstructor(access = AccessLevel.PROTECTED)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Builder
@Immutable
@Entity
@Table(name = "rag_queries")
@EntityListeners(AuditingEntityListener.class)
public class RagQuery {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", updatable = false, nullable = false)
    private String id;

    @Column(name = "question", nullable = false, updatable = false, columnDefinition = "TEXT")
    private String question;

    @Column(name = "answer", updatable = false, columnDefinition = "TEXT")
    private String answer;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "retrieved_chunk_ids", nullable = false, updatable = false, columnDefinition = "jsonb")
    private JsonNode retrievedChunkIds;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "filters", nullable = false, updatable = false, columnDefinition = "jsonb")
    private JsonNode filters;

    @Column(name = "latency_ms", nullable = false, updatable = false)
    private Integer latencyMs;

    @Column(name = "model", nullable = false, updatable = false, length = 255)
    private String model;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @CreatedBy
    @Column(name = "created_by", nullable = false, updatable = false)
    private String createdBy;
}
