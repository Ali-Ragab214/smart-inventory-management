package ali.ragab.saas_multi_tennant_app.mappers;

import ali.ragab.saas_multi_tennant_app.entities.AgentRun;
import ali.ragab.saas_multi_tennant_app.entities.AgentRunLog;
import ali.ragab.saas_multi_tennant_app.entities.ApprovalRequest;
import ali.ragab.saas_multi_tennant_app.responses.AgentRunLogResponse;
import ali.ragab.saas_multi_tennant_app.responses.AgentRunResponse;
import ali.ragab.saas_multi_tennant_app.responses.ApprovalResponse;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class AgentMapper {

    public AgentRunResponse toRunResponse(
            final AgentRun run,
            final List<AgentRunLogResponse> logs,
            final List<ApprovalResponse> approvals) {
        if (run == null) {
            return null;
        }
        return AgentRunResponse.builder()
                .id(run.getId())
                .agentType(run.getAgentType())
                .status(run.getStatus())
                .trigger(run.getTrigger())
                .startedAt(run.getStartedAt())
                .finishedAt(run.getFinishedAt())
                .summary(run.getSummary())
                .error(run.getError())
                .createdAt(run.getCreatedAt())
                .createdBy(run.getCreatedBy())
                .logs(logs)
                .approvals(approvals)
                .build();
    }

    public AgentRunLogResponse toLogResponse(final AgentRunLog entry) {
        if (entry == null) {
            return null;
        }
        return AgentRunLogResponse.builder()
                .id(entry.getId())
                .agentType(entry.getAgentType())
                .runId(entry.getRunId())
                .stepNumber(entry.getStepNumber())
                .stepName(entry.getStepName())
                .input(entry.getInput())
                .output(entry.getOutput())
                .status(entry.getStatus())
                .error(entry.getError())
                .linkedApprovalId(entry.getLinkedApprovalId())
                .timestamp(entry.getCreatedAt())
                .createdBy(entry.getCreatedBy())
                .build();
    }

    public ApprovalResponse toApprovalResponse(
            final ApprovalRequest approval,
            final String reviewedByName,
            final String targetSummary,
            final AgentRunResponse run,
            final List<AgentRunLogResponse> logs) {
        if (approval == null) {
            return null;
        }
        return ApprovalResponse.builder()
                .id(approval.getId())
                .agentType(approval.getAgentType())
                .runId(approval.getRunId())
                .stepNumber(approval.getStepNumber())
                .payload(approval.getPayload())
                .reasoning(approval.getReasoning())
                .status(approval.getStatus())
                .reviewedBy(approval.getReviewedBy())
                .reviewedByName(reviewedByName)
                .reviewedAt(approval.getReviewedAt())
                .reviewedPayload(approval.getReviewedPayload())
                .reviewNote(approval.getReviewNote())
                .targetType(approval.getTargetType())
                .targetId(approval.getTargetId())
                .targetSummary(targetSummary)
                .processed(approval.getProcessed())
                .processingError(approval.getProcessingError())
                .version(approval.getVersion())
                .createdAt(approval.getCreatedAt())
                .createdBy(approval.getCreatedBy())
                .run(run)
                .logs(logs)
                .build();
    }
}
