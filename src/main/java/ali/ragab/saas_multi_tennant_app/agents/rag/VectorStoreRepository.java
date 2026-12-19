package ali.ragab.saas_multi_tennant_app.agents.rag;

import ali.ragab.saas_multi_tennant_app.config.TenantContext;
import ali.ragab.saas_multi_tennant_app.config.TenantSchemaName;
import ali.ragab.saas_multi_tennant_app.config.TenantSchemaResolver;
import ali.ragab.saas_multi_tennant_app.exceptions.ConflictException;
import ali.ragab.saas_multi_tennant_app.exceptions.InvalidRequestException;
import ali.ragab.saas_multi_tennant_app.exceptions.ResourceNotFoundException;
import ali.ragab.saas_multi_tennant_app.exceptions.TenantResolutionException;
import ali.ragab.saas_multi_tennant_app.properties.RagEmbeddingProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.AuditorAware;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Date;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class VectorStoreRepository {

    private static final int DATABASE_VECTOR_DIMENSION = 768;

    private final JdbcTemplate jdbcTemplate;
    private final TenantSchemaResolver tenantSchemaResolver;
    private final AuditorAware<String> auditorAware;
    private final RagEmbeddingProperties ragEmbeddingProperties;


    public void insert(final VectorChunkWrite write) {
        if (write == null) {
            throw new InvalidRequestException("Vector chunk write is required");
        }

        final TenantTables tables = tenantTables();
        insertIntoActiveDocument(tables, write);
    }


    @Transactional(propagation = Propagation.MANDATORY)
    public void replaceActiveDocumentChunks(
            final String documentId,
            final KnowledgeSourceType expectedSourceType,
            final List<VectorChunkWrite> replacementChunks) {
        validateReplacementRequest(documentId, expectedSourceType, replacementChunks);

        final TenantTables tables = tenantTables();
        requireActiveDocument(tables, documentId, expectedSourceType);
        jdbcTemplate.update("DELETE FROM %s WHERE document_id = ?".formatted(tables.knowledgeChunks()), documentId);

        for (final VectorChunkWrite chunk : replacementChunks) {
            insertIntoActiveDocument(tables, chunk);
        }
    }

    /** Deletes all chunks belonging to an active knowledge document in the current tenant schema. */
    @Transactional(propagation = Propagation.MANDATORY)
    public int deleteActiveDocumentChunks(final String documentId) {
        if (documentId == null || documentId.isBlank()) {
            throw new InvalidRequestException("Knowledge document id is required");
        }
        final TenantTables tables = tenantTables();
        final List<String> active = jdbcTemplate.query(
                "SELECT id FROM %s WHERE id = ? AND deleted = false".formatted(tables.knowledgeDocuments()),
                (rs, rowNum) -> rs.getString("id"),
                documentId);
        if (active.isEmpty()) {
            throw new ResourceNotFoundException("Knowledge document was not found");
        }
        return jdbcTemplate.update(
                "DELETE FROM %s WHERE document_id = ?".formatted(tables.knowledgeChunks()),
                documentId);
    }

    private void insertIntoActiveDocument(final TenantTables tables, final VectorChunkWrite write) {
        final String vector = serializeAndValidateVector(write.embedding());
        final String actor = auditorAware.getCurrentAuditor().orElse("SYSTEM");
        final String sql = """
                INSERT INTO %s (
                    id, document_id, chunk_index, content, token_count,
                    source_type, vendor_id, sku, doc_date, embedding, created_by
                )
                SELECT ?, d.id, ?, ?, ?, d.source_type,
                       d.vendor_id,
                       COALESCE(NULLIF(d.metadata -> 'chunkMetadata' -> (?::int) ->> 'sku', ''), d.sku),
                       COALESCE(NULLIF(d.metadata -> 'chunkMetadata' -> (?::int) ->> 'documentDate', '')::date, d.doc_date),
                       ?::public.vector, ?
                FROM %s d
                WHERE d.id = ?
                  AND d.deleted = false
                  AND d.source_type = ?
                """.formatted(tables.knowledgeChunks(), tables.knowledgeDocuments());

        final int affectedRows;
        try {
            affectedRows = jdbcTemplate.update(sql,
                    UUID.randomUUID().toString(),
                    write.chunkIndex(),
                    write.content(),
                    write.tokenCount(),
                    write.chunkIndex(),
                    write.chunkIndex(),
                    vector,
                    actor,
                    write.documentId(),
                    write.expectedSourceType().name());
        } catch (final DuplicateKeyException ex) {
            throw new ConflictException("A knowledge chunk already exists for this document and chunk index");
        }

        if (affectedRows == 0) {
            throw writePreconditionFailure(write);
        }
        if (affectedRows != 1) {
            throw new IllegalStateException("Unexpected number of knowledge chunks inserted: " + affectedRows);
        }
    }

    public List<VectorSearchResult> search(final float[] queryEmbedding, final VectorSearchFilter filter) {
        final TenantTables tables = tenantTables();
        final String vector = serializeAndValidateVector(queryEmbedding);
        final VectorSearchFilter effectiveFilter = filter == null ? VectorSearchFilter.defaults() : filter;
        final List<Object> parameters = new ArrayList<>();
        parameters.add(vector);

        final StringBuilder where = new StringBuilder(" WHERE d.deleted = false");
        appendFilters(where, parameters, effectiveFilter);

        final String sql = """
                WITH ranked_chunks AS (
                    SELECT c.id, c.document_id, c.chunk_index, c.content, c.token_count,
                           d.source_type, c.vendor_id, c.sku, c.doc_date,
                           c.embedding <=> ?::public.vector AS cosine_distance
                    FROM %s c
                    JOIN %s d ON d.id = c.document_id
                %s
                )
                SELECT id, document_id, chunk_index, content, token_count,
                       source_type, vendor_id, sku, doc_date, cosine_distance,
                       1.0 - cosine_distance AS similarity
                FROM ranked_chunks
                ORDER BY cosine_distance ASC, id ASC
                LIMIT ?
                """.formatted(tables.knowledgeChunks(), tables.knowledgeDocuments(), where);
        parameters.add(effectiveFilter.topK());

        return jdbcTemplate.query(sql, (resultSet, rowNumber) -> {
            final Date documentDate = resultSet.getDate("doc_date");
            return new VectorSearchResult(
                    resultSet.getString("id"),
                    resultSet.getString("document_id"),
                    resultSet.getInt("chunk_index"),
                    resultSet.getString("content"),
                    resultSet.getInt("token_count"),
                    KnowledgeSourceType.valueOf(resultSet.getString("source_type")),
                    resultSet.getString("vendor_id"),
                    resultSet.getString("sku"),
                    documentDate == null ? null : documentDate.toLocalDate(),
                    resultSet.getDouble("cosine_distance"),
                    resultSet.getDouble("similarity"));
        }, parameters.toArray());
    }

    private void appendFilters(final StringBuilder where, final List<Object> parameters,
                               final VectorSearchFilter filter) {
        if (filter.sourceType() != null) {
            where.append(" AND d.source_type = ?");
            parameters.add(filter.sourceType().name());
        }
        if (filter.vendorId() != null) {
            where.append(" AND c.vendor_id = ?");
            parameters.add(filter.vendorId());
        }
        if (filter.sku() != null) {
            where.append(" AND c.sku = ?");
            parameters.add(filter.sku());
        }
        if (filter.documentDateFrom() != null) {
            where.append(" AND c.doc_date >= ?");
            parameters.add(Date.valueOf(filter.documentDateFrom()));
        }
        if (filter.documentDateTo() != null) {
            where.append(" AND c.doc_date <= ?");
            parameters.add(Date.valueOf(filter.documentDateTo()));
        }
    }

    private RuntimeException writePreconditionFailure(final VectorChunkWrite write) {
        return writePreconditionFailure(write.documentId(), write.expectedSourceType());
    }

    private RuntimeException writePreconditionFailure(
            final String documentId,
            final KnowledgeSourceType expectedSourceType) {
        final TenantTables tables = tenantTables();
        final List<DocumentState> documents = jdbcTemplate.query(
                "SELECT source_type, deleted FROM %s WHERE id = ?".formatted(tables.knowledgeDocuments()),
                (resultSet, rowNumber) -> new DocumentState(
                        resultSet.getString("source_type"), resultSet.getBoolean("deleted")),
                documentId);
        if (documents.isEmpty()) {
            return new ResourceNotFoundException("Knowledge document was not found");
        }

        final DocumentState document = documents.getFirst();
        if (document.deleted()) {
            return new ResourceNotFoundException("Knowledge document is deleted");
        }
        if (!expectedSourceType.name().equals(document.sourceType())) {
            return new ConflictException("Knowledge document source type does not match the expected source type");
        }
        return new IllegalStateException("Knowledge chunk was not inserted");
    }

    private void requireActiveDocument(
            final TenantTables tables,
            final String documentId,
            final KnowledgeSourceType expectedSourceType) {
        final List<String> sourceTypes = jdbcTemplate.query(
                "SELECT source_type FROM %s WHERE id = ? AND deleted = false".formatted(tables.knowledgeDocuments()),
                (resultSet, rowNumber) -> resultSet.getString("source_type"),
                documentId);
        if (sourceTypes.isEmpty()) {
            throw writePreconditionFailure(documentId, expectedSourceType);
        }
        if (!expectedSourceType.name().equals(sourceTypes.getFirst())) {
            throw new ConflictException("Knowledge document source type does not match the expected source type");
        }
    }

    private void validateReplacementRequest(
            final String documentId,
            final KnowledgeSourceType expectedSourceType,
            final List<VectorChunkWrite> replacementChunks) {
        if (documentId == null || documentId.isBlank()) {
            throw new InvalidRequestException("Knowledge document id is required");
        }
        if (expectedSourceType == null) {
            throw new InvalidRequestException("Expected knowledge source type is required");
        }
        if (replacementChunks == null || replacementChunks.isEmpty()) {
            throw new InvalidRequestException("Replacement knowledge chunks must not be empty");
        }

        final Set<Integer> chunkIndexes = new HashSet<>();
        for (final VectorChunkWrite chunk : replacementChunks) {
            if (chunk == null) {
                throw new InvalidRequestException("Replacement knowledge chunk is required");
            }
            if (!documentId.equals(chunk.documentId())) {
                throw new InvalidRequestException("Replacement chunk document id does not match the target document");
            }
            if (chunk.expectedSourceType() != expectedSourceType) {
                throw new InvalidRequestException("Replacement chunk source type does not match the target document");
            }
            if (!chunkIndexes.add(chunk.chunkIndex())) {
                throw new InvalidRequestException("Replacement chunks must not contain duplicate chunk indexes");
            }
            serializeAndValidateVector(chunk.embedding());
        }
    }

    private String serializeAndValidateVector(final float[] embedding) {
        if (embedding == null || embedding.length == 0) {
            throw new InvalidRequestException("Embedding must not be empty");
        }
        if (ragEmbeddingProperties.getEmbeddingDimension() != DATABASE_VECTOR_DIMENSION) {
            throw new IllegalStateException("Configured embedding dimension does not match the database vector dimension");
        }
        if (embedding.length != ragEmbeddingProperties.getEmbeddingDimension()
                || embedding.length != DATABASE_VECTOR_DIMENSION) {
            throw new InvalidRequestException("Embedding dimension does not match the configured database dimension");
        }

        double squaredNorm = 0.0d;
        final StringBuilder serialized = new StringBuilder(embedding.length * 12 + 2);
        serialized.append('[');
        for (int index = 0; index < embedding.length; index++) {
            final float value = embedding[index];
            if (!Float.isFinite(value)) {
                throw new InvalidRequestException("Embedding contains a non-finite value");
            }
            squaredNorm += (double) value * value;
            if (!Double.isFinite(squaredNorm)) {
                throw new InvalidRequestException("Embedding norm is not finite");
            }
            if (index > 0) {
                serialized.append(',');
            }
            serialized.append(Float.toString(value));
        }
        if (squaredNorm == 0.0d) {
            throw new InvalidRequestException("Embedding must not have zero norm");
        }
        return serialized.append(']').toString();
    }

    private TenantTables tenantTables() {
        final String tenantId = TenantContext.requireTenant();
        final String resolvedSchema = TenantSchemaName.validateTenantSchema(
                tenantSchemaResolver.resolveTenantSchema(tenantId));
        final String contextSchema = TenantContext.getCurrentSchema();
        if (contextSchema != null) {
            final String validatedContextSchema = TenantSchemaName.validateTenantSchema(contextSchema);
            if (!resolvedSchema.equals(validatedContextSchema)) {
                throw new TenantResolutionException("Tenant context schema does not match the resolved tenant schema");
            }
        }
        final String quotedSchema = TenantSchemaName.quote(resolvedSchema);
        return new TenantTables(quotedSchema + ".knowledge_chunks", quotedSchema + ".knowledge_documents");
    }

    private record TenantTables(String knowledgeChunks, String knowledgeDocuments) {
    }

    private record DocumentState(String sourceType, boolean deleted) {
    }
}
