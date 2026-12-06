package ali.ragab.saas_multi_tennant_app.services.impl;

import ali.ragab.saas_multi_tennant_app.agents.common.AgentRunContext;
import ali.ragab.saas_multi_tennant_app.agents.common.AgentRunStatus;
import ali.ragab.saas_multi_tennant_app.agents.common.AgentType;
import ali.ragab.saas_multi_tennant_app.common.PageResponse;
import ali.ragab.saas_multi_tennant_app.entities.AgentRun;
import ali.ragab.saas_multi_tennant_app.entities.AgentRunLog;
import ali.ragab.saas_multi_tennant_app.entities.ApprovalRequest;
import ali.ragab.saas_multi_tennant_app.exceptions.InvalidRequestException;
import ali.ragab.saas_multi_tennant_app.mappers.AgentMapper;
import ali.ragab.saas_multi_tennant_app.repositories.AgentRunLogRepository;
import ali.ragab.saas_multi_tennant_app.repositories.AgentRunRepository;
import ali.ragab.saas_multi_tennant_app.repositories.ApprovalRequestRepository;
import ali.ragab.saas_multi_tennant_app.responses.AgentRunLogResponse;
import ali.ragab.saas_multi_tennant_app.responses.AgentRunResponse;
import ali.ragab.saas_multi_tennant_app.responses.ApprovalResponse;
import ali.ragab.saas_multi_tennant_app.services.AgentRunService;
import jakarta.persistence.EntityNotFoundException;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
public class AgentRunServiceImpl implements AgentRunService {

    private final AgentRunRepository agentRunRepository;
    private final AgentRunLogRepository agentRunLogRepository;
    private final ApprovalRequestRepository approvalRequestRepository;
    private final AgentMapper agentMapper;
    private final ObjectMapper objectMapper;

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public AgentRun startRun(final AgentType agentType, final String trigger) {
        if (agentType == null) {
            throw new InvalidRequestException("Agent type is required");
        }
        if (trigger == null || trigger.isBlank()) {
            throw new InvalidRequestException("Trigger is required");
        }
        final AgentRun run = AgentRun.builder()
                .agentType(agentType)
                .status(AgentRunStatus.RUNNING)
                .trigger(trigger)
                .startedAt(LocalDateTime.now())
                .build();
        final AgentRun saved = agentRunRepository.save(run);
        log.debug("Started agent run id={} agentType={} trigger={}", saved.getId(), agentType, trigger);
        return saved;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public AgentRunContext startRunContext(final AgentType agentType, final String trigger) {
        final AgentRun run = startRun(agentType, trigger);
        return new AgentRunContext(run.getId(), run.getAgentType());
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public AgentRunLog logStep(
            final String runId,
            final int stepNumber,
            final String stepName,
            final JsonNode input,
            final JsonNode output,
            final String status,
            final String error,
            final String linkedApprovalId) {
        if (runId == null || runId.isBlank()) {
            throw new InvalidRequestException("Run ID is required");
        }
        if (stepName == null || stepName.isBlank()) {
            throw new InvalidRequestException("Step name is required");
        }
        if (status == null || status.isBlank()) {
            throw new InvalidRequestException("Step status is required");
        }

        final AgentRun run = findRunOrThrow(runId);
        final int currentMax = agentRunLogRepository.findMaxStepNumberByRunId(runId);
        final int expectedStep = currentMax + 1;
        if (stepNumber != expectedStep) {
            throw new InvalidRequestException(
                    "Invalid step number " + stepNumber + " for run " + runId + "; expected " + expectedStep);
        }

        final AgentRunLog entry = AgentRunLog.builder()
                .agentType(run.getAgentType())
                .runId(run.getId())
                .stepNumber(stepNumber)
                .stepName(stepName)
                .input(input)
                .output(output)
                .status(status)
                .error(error)
                .linkedApprovalId(linkedApprovalId)
                .build();

        return agentRunLogRepository.save(entry);
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public AgentRunLog logStep(
            final AgentRunContext context,
            final String stepName,
            final Object input,
            final Object output,
            final String status,
            final String error,
            final String linkedApprovalId) {
        if (context == null) {
            throw new InvalidRequestException("AgentRunContext is required");
        }
        final JsonNode inputNode = toJsonNode(input);
        final JsonNode outputNode = toJsonNode(output);
        return logStep(
                context.getRunId(),
                context.nextStep(),
                stepName,
                inputNode,
                outputNode,
                status,
                error,
                linkedApprovalId
        );
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public AgentRun markWaitingApproval(final String runId, final String summary) {
        final AgentRun run = findRunOrThrow(runId);
        if (run.getStatus() != AgentRunStatus.RUNNING) {
            throw new IllegalStateException(
                    "Cannot transition run " + runId + " to WAITING_APPROVAL from " + run.getStatus());
        }
        run.setStatus(AgentRunStatus.WAITING_APPROVAL);
        if (summary != null) {
            run.setSummary(summary);
        }
        return agentRunRepository.save(run);
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public AgentRun completeRun(final String runId, final String summary) {
        final AgentRun run = findRunOrThrow(runId);
        if (run.getStatus() != AgentRunStatus.RUNNING && run.getStatus() != AgentRunStatus.WAITING_APPROVAL) {
            throw new IllegalStateException(
                    "Cannot complete run " + runId + " from status " + run.getStatus());
        }
        run.setStatus(AgentRunStatus.COMPLETED);
        run.setFinishedAt(LocalDateTime.now());
        if (summary != null) {
            run.setSummary(summary);
        }
        return agentRunRepository.save(run);
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public AgentRun failRun(final String runId, final String error) {
        final AgentRun run = findRunOrThrow(runId);
        if (run.getStatus() == AgentRunStatus.COMPLETED || run.getStatus() == AgentRunStatus.FAILED) {
            throw new IllegalStateException(
                    "Cannot fail run " + runId + " from terminal status " + run.getStatus());
        }
        run.setStatus(AgentRunStatus.FAILED);
        run.setFinishedAt(LocalDateTime.now());
        run.setError(error);
        return agentRunRepository.save(run);
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public AgentRun escalateRun(final String runId, final String summary) {
        final AgentRun run = findRunOrThrow(runId);
        if (run.getStatus() != AgentRunStatus.RUNNING && run.getStatus() != AgentRunStatus.WAITING_APPROVAL) {
            throw new IllegalStateException(
                    "Cannot escalate run " + runId + " from status " + run.getStatus());
        }
        run.setStatus(AgentRunStatus.ESCALATED);
        run.setFinishedAt(LocalDateTime.now());
        if (summary != null) {
            run.setSummary(summary);
        }
        return agentRunRepository.save(run);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<AgentRunResponse> findAll(
            final AgentType agentType,
            final AgentRunStatus status,
            final int page,
            final int size) {
        final PageRequest pageRequest = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "startedAt"));
        final Specification<AgentRun> spec = (root, query, cb) -> {
            final List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.isFalse(root.get("deleted")));
            if (agentType != null) {
                predicates.add(cb.equal(root.get("agentType"), agentType));
            }
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
        final Page<AgentRun> runs = agentRunRepository.findAll(spec, pageRequest);
        return PageResponse.of(runs.map(run -> agentMapper.toRunResponse(run, null, null)));
    }

    @Override
    @Transactional(readOnly = true)
    public AgentRunResponse findById(final String runId) {
        final AgentRun run = findRunOrThrow(runId);
        final List<AgentRunLogResponse> logs = agentRunLogRepository.findByRunIdOrderByStepNumberAsc(runId)
                .stream()
                .map(agentMapper::toLogResponse)
                .toList();
        final List<ApprovalRequest> approvals = approvalRequestRepository
                .findByRunIdAndDeletedFalseOrderByCreatedAtAsc(runId);
        final List<ApprovalResponse> approvalResponses = approvals.stream()
                .map(a -> agentMapper.toApprovalResponse(a, null, null, null, null))
                .toList();
        return agentMapper.toRunResponse(run, logs, approvalResponses);
    }

    @Override
    @Transactional(readOnly = true)
    public List<AgentRunLogResponse> findLogs(final String runId) {
        findRunOrThrow(runId);
        return agentRunLogRepository.findByRunIdOrderByStepNumberAsc(runId)
                .stream()
                .map(agentMapper::toLogResponse)
                .toList();
    }

    private AgentRun findRunOrThrow(final String runId) {
        return agentRunRepository.findByIdAndDeletedFalse(runId)
                .orElseThrow(() -> new EntityNotFoundException("Agent run does not exist: " + runId));
    }

    private JsonNode toJsonNode(final Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof JsonNode node) {
            return node;
        }
        return objectMapper.valueToTree(value);
    }
}
