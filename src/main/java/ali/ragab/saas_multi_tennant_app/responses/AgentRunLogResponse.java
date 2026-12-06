package ali.ragab.saas_multi_tennant_app.responses;

import ali.ragab.saas_multi_tennant_app.agents.common.AgentType;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tools.jackson.databind.JsonNode;

import java.time.LocalDateTime;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class AgentRunLogResponse {

    private String id;
    private AgentType agentType;
    private String runId;
    private Integer stepNumber;
    private String stepName;
    private JsonNode input;
    private JsonNode output;
    private String status;
    private String error;
    private String linkedApprovalId;
    private LocalDateTime timestamp;
    private String createdBy;
}
