package ali.ragab.saas_multi_tennant_app.services;

import ali.ragab.saas_multi_tennant_app.agents.common.AgentType;
import ali.ragab.saas_multi_tennant_app.agents.common.ApprovalStatus;
import ali.ragab.saas_multi_tennant_app.common.PageResponse;
import ali.ragab.saas_multi_tennant_app.entities.ApprovalRequest;
import ali.ragab.saas_multi_tennant_app.requests.ApprovalDecisionRequest;
import ali.ragab.saas_multi_tennant_app.responses.ApprovalResponse;
import tools.jackson.databind.JsonNode;

public interface ApprovalService {

    ApprovalRequest createApproval(
            AgentType agentType,
            String runId,
            Integer stepNumber,
            JsonNode payload,
            String reasoning,
            String targetType,
            String targetId
    );

    PageResponse<ApprovalResponse> findAll(ApprovalStatus status, AgentType agentType, int page, int size);

    ApprovalResponse findById(String id);

    ApprovalResponse approve(String id, ApprovalDecisionRequest request);

    ApprovalResponse reject(String id, ApprovalDecisionRequest request);
}
