package ali.ragab.saas_multi_tennant_app.responses;

import ali.ragab.saas_multi_tennant_app.agents.common.AgentType;
import ali.ragab.saas_multi_tennant_app.agents.common.ApprovalStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tools.jackson.databind.JsonNode;

import java.time.LocalDateTime;
import java.util.List;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class ApprovalResponse {

    private String id;
    private AgentType agentType;
    private String runId;
    private Integer stepNumber;
    private JsonNode payload;
    private String reasoning;
    private ApprovalStatus status;
    private String reviewedBy;
    private String reviewedByName;
    private LocalDateTime reviewedAt;
    private JsonNode reviewedPayload;
    private String reviewNote;
    private String targetType;
    private String targetId;
    private String targetSummary;
    private Boolean processed;
    private String processingError;
    private Long version;
    private LocalDateTime createdAt;
    private String createdBy;
    private AgentRunResponse run;
    private List<AgentRunLogResponse> logs;
}
