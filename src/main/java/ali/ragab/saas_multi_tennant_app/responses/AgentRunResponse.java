package ali.ragab.saas_multi_tennant_app.responses;

import ali.ragab.saas_multi_tennant_app.agents.common.AgentRunStatus;
import ali.ragab.saas_multi_tennant_app.agents.common.AgentType;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.List;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class AgentRunResponse {

    private String id;
    private AgentType agentType;
    private AgentRunStatus status;
    private String trigger;
    private LocalDateTime startedAt;
    private LocalDateTime finishedAt;
    private String summary;
    private String error;
    private LocalDateTime createdAt;
    private String createdBy;
    private List<AgentRunLogResponse> logs;
    private List<ApprovalResponse> approvals;
}
