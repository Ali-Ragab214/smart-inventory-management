package ali.ragab.saas_multi_tennant_app.services;

import ali.ragab.saas_multi_tennant_app.agents.common.AgentRunContext;
import ali.ragab.saas_multi_tennant_app.agents.common.AgentRunStatus;
import ali.ragab.saas_multi_tennant_app.agents.common.AgentType;
import ali.ragab.saas_multi_tennant_app.common.PageResponse;
import ali.ragab.saas_multi_tennant_app.entities.AgentRun;
import ali.ragab.saas_multi_tennant_app.entities.AgentRunLog;
import ali.ragab.saas_multi_tennant_app.responses.AgentRunLogResponse;
import ali.ragab.saas_multi_tennant_app.responses.AgentRunResponse;
import tools.jackson.databind.JsonNode;

import java.util.List;

public interface AgentRunService {

    AgentRun startRun(AgentType agentType, String trigger);

    AgentRunContext startRunContext(AgentType agentType, String trigger);

    AgentRunLog logStep(
            String runId,
            int stepNumber,
            String stepName,
            JsonNode input,
            JsonNode output,
            String status,
            String error,
            String linkedApprovalId
    );

    AgentRunLog logStep(
            AgentRunContext context,
            String stepName,
            Object input,
            Object output,
            String status,
            String error,
            String linkedApprovalId
    );

    AgentRun markWaitingApproval(String runId, String summary);

    AgentRun completeRun(String runId, String summary);

    AgentRun failRun(String runId, String error);

    AgentRun escalateRun(String runId, String summary);

    PageResponse<AgentRunResponse> findAll(AgentType agentType, AgentRunStatus status, int page, int size);

    AgentRunResponse findById(String runId);

    List<AgentRunLogResponse> findLogs(String runId);
}
