package ali.ragab.saas_multi_tennant_app.responses;

import ali.ragab.saas_multi_tennant_app.agents.rag.KnowledgeSourceType;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Summary of a tenant-scoped knowledge reindex run. */
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class KnowledgeReindexResponse {

    private KnowledgeSourceType sourceType;
    private int processedCount;
    private int readyCount;
    private int failedCount;
    private int skippedCount;
    private int deletedCount;
}
