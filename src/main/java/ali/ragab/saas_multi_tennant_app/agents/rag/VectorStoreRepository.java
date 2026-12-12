package ali.ragab.saas_multi_tennant_app.agents.rag;

import ali.ragab.saas_multi_tennant_app.config.TenantContext;
import ali.ragab.saas_multi_tennant_app.config.TenantSchemaName;
import ali.ragab.saas_multi_tennant_app.config.TenantSchemaResolver;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class VectorStoreRepository {

    private final JdbcTemplate jdbcTemplate;
    private final TenantSchemaResolver tenantSchemaResolver;

    /**
     * Resolves a server-trusted schema for every future JDBC operation. JDBC does
     * not participate in Hibernate's tenant connection provider, so callers must
     * use the resulting qualified table names rather than rely on search_path.
     */
    String knowledgeChunksTable() {
        return qualifiedTable("knowledge_chunks");
    }

    String knowledgeDocumentsTable() {
        return qualifiedTable("knowledge_documents");
    }

    /**
     * Future similarity queries must start from this join so chunks belonging to
     * soft-deleted documents are never returned by custom JDBC reads.
     */
    String activeChunksFromClause() {
        return knowledgeChunksTable() + " c JOIN " + knowledgeDocumentsTable()
                + " d ON d.id = c.document_id WHERE d.deleted = false";
    }

    JdbcTemplate jdbcTemplate() {
        return jdbcTemplate;
    }

    private String qualifiedTable(final String tableName) {
        final String schema = TenantContext.getCurrentSchema() != null
                ? TenantContext.getCurrentSchema()
                : tenantSchemaResolver.resolveTenantSchema(TenantContext.requireTenant());
        final String validatedSchema = TenantSchemaName.validateTenantSchema(schema);
        return TenantSchemaName.quote(validatedSchema) + "." + tableName;
    }
}
