package ali.ragab.saas_multi_tennant_app.requests;

import ali.ragab.saas_multi_tennant_app.agents.rag.KnowledgeSourceType;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class KnowledgeReindexRequest {

    private KnowledgeSourceType sourceType;
}
