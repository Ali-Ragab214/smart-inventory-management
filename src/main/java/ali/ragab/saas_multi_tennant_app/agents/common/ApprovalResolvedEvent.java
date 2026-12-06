package ali.ragab.saas_multi_tennant_app.agents.common;

import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class ApprovalResolvedEvent {

    private final String approvalId;
    private final AgentType agentType;
    private final ApprovalStatus status;
    private final String runId;
    private final String tenantId;
    private final String tenantSchema;
}
