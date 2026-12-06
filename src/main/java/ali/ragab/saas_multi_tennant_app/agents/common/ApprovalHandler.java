package ali.ragab.saas_multi_tennant_app.agents.common;

import ali.ragab.saas_multi_tennant_app.entities.ApprovalRequest;

public interface ApprovalHandler {

    boolean supports(AgentType agentType);

    void handle(ApprovalRequest approvalRequest);
}
