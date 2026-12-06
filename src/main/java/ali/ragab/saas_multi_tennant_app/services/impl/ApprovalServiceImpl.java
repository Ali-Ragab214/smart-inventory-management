package ali.ragab.saas_multi_tennant_app.services.impl;

import ali.ragab.saas_multi_tennant_app.agents.common.AgentType;
import ali.ragab.saas_multi_tennant_app.agents.common.ApprovalResolvedEvent;
import ali.ragab.saas_multi_tennant_app.agents.common.ApprovalStatus;
import ali.ragab.saas_multi_tennant_app.common.PageResponse;
import ali.ragab.saas_multi_tennant_app.config.TenantContext;
import ali.ragab.saas_multi_tennant_app.entities.AgentRun;
import ali.ragab.saas_multi_tennant_app.entities.ApprovalRequest;
import ali.ragab.saas_multi_tennant_app.exceptions.ConflictException;
import ali.ragab.saas_multi_tennant_app.exceptions.InvalidRequestException;
import ali.ragab.saas_multi_tennant_app.exceptions.TenantResolutionException;
import ali.ragab.saas_multi_tennant_app.mappers.AgentMapper;
import ali.ragab.saas_multi_tennant_app.repositories.AgentRunLogRepository;
import ali.ragab.saas_multi_tennant_app.repositories.AgentRunRepository;
import ali.ragab.saas_multi_tennant_app.repositories.ApprovalRequestRepository;
import ali.ragab.saas_multi_tennant_app.repositories.PurchaseOrderRepository;
import ali.ragab.saas_multi_tennant_app.repositories.UserRepository;
import ali.ragab.saas_multi_tennant_app.requests.ApprovalDecisionRequest;
import ali.ragab.saas_multi_tennant_app.responses.AgentRunLogResponse;
import ali.ragab.saas_multi_tennant_app.responses.AgentRunResponse;
import ali.ragab.saas_multi_tennant_app.responses.ApprovalResponse;
import ali.ragab.saas_multi_tennant_app.services.AgentRunService;
import ali.ragab.saas_multi_tennant_app.services.ApprovalService;
import jakarta.persistence.EntityNotFoundException;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
@Slf4j
public class ApprovalServiceImpl implements ApprovalService {

    private static final String TARGET_TYPE_PURCHASE_ORDER = "PURCHASE_ORDER";

    private final ApprovalRequestRepository approvalRequestRepository;
    private final AgentRunRepository agentRunRepository;
    private final AgentRunLogRepository agentRunLogRepository;
    private final PurchaseOrderRepository purchaseOrderRepository;
    private final UserRepository userRepository;
    private final AgentRunService agentRunService;
    private final AgentMapper agentMapper;
    private final ApplicationEventPublisher eventPublisher;
    private final ObjectMapper objectMapper;

    @Override
    @Transactional
    public ApprovalRequest createApproval(
            final AgentType agentType,
            final String runId,
            final Integer stepNumber,
            final JsonNode payload,
            final String reasoning,
            final String targetType,
            final String targetId) {
        if (agentType == null) {
            throw new InvalidRequestException("Agent type is required");
        }
        if (payload == null || payload.isNull()) {
            throw new InvalidRequestException("Approval payload is required");
        }
        if (runId != null && stepNumber != null
                && approvalRequestRepository.existsByRunIdAndStepNumberAndStatusAndDeletedFalse(
                        runId, stepNumber, ApprovalStatus.PENDING)) {
            throw new ConflictException(
                    "A pending approval already exists for run " + runId + " step " + stepNumber);
        }

        final ApprovalRequest approval = ApprovalRequest.builder()
                .agentType(agentType)
                .runId(runId)
                .stepNumber(stepNumber)
                .payload(payload)
                .reasoning(reasoning)
                .status(ApprovalStatus.PENDING)
                .targetType(targetType)
                .targetId(targetId)
                .processed(false)
                .build();

        final ApprovalRequest saved = approvalRequestRepository.save(approval);
        log.info("AUDIT APPROVAL_CREATED id={} agentType={} runId={} stepNumber={} targetType={} targetId={}",
                saved.getId(), agentType, runId, stepNumber, targetType, targetId);
        return saved;
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<ApprovalResponse> findAll(
            final ApprovalStatus status,
            final AgentType agentType,
            final int page,
            final int size) {
        final PageRequest pageRequest = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt"));
        final Specification<ApprovalRequest> spec = (root, query, cb) -> {
            final List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.isFalse(root.get("deleted")));
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            if (agentType != null) {
                predicates.add(cb.equal(root.get("agentType"), agentType));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };

        final Page<ApprovalRequest> approvals = approvalRequestRepository.findAll(spec, pageRequest);
        return PageResponse.of(approvals.map(a -> agentMapper.toApprovalResponse(
                a,
                resolveReviewerName(a.getReviewedBy()),
                resolveTargetSummary(a),
                null,
                null
        )));
    }

    @Override
    @Transactional(readOnly = true)
    public ApprovalResponse findById(final String id) {
        final ApprovalRequest approval = findApprovalOrThrow(id);

        AgentRunResponse runResponse = null;
        List<AgentRunLogResponse> logResponses = null;
        if (approval.getRunId() != null) {
            final AgentRun run = agentRunRepository.findByIdAndDeletedFalse(approval.getRunId()).orElse(null);
            logResponses = agentRunLogRepository.findByRunIdOrderByStepNumberAsc(approval.getRunId())
                    .stream()
                    .map(agentMapper::toLogResponse)
                    .toList();
            if (run != null) {
                runResponse = agentMapper.toRunResponse(run, null, null);
            }
        }

        return agentMapper.toApprovalResponse(
                approval,
                resolveReviewerName(approval.getReviewedBy()),
                resolveTargetSummary(approval),
                runResponse,
                logResponses
        );
    }

    @Override
    @Transactional
    public ApprovalResponse approve(final String id, final ApprovalDecisionRequest request) {
        final String tenantSchema = requireTenantSchema();
        final ApprovalRequest approval = findApprovalOrThrow(id);
        ensurePending(approval);

        final String actor = currentActor();
        if (request != null && request.getEditedPayload() != null && !request.getEditedPayload().isNull()) {
            if (approval.getTargetId() != null && !approval.getTargetId().isBlank()) {
                throw new InvalidRequestException(
                        "Editing payload is not supported when approving an already-created "
                                + (approval.getTargetType() != null ? approval.getTargetType() : "target")
                                + " (" + approval.getTargetId() + ")");
            }
            approval.setReviewedPayload(request.getEditedPayload());
        }
        approval.setStatus(ApprovalStatus.APPROVED);
        approval.setReviewedBy(actor);
        approval.setReviewedAt(LocalDateTime.now());
        if (request != null && request.getNote() != null) {
            approval.setReviewNote(request.getNote());
        }

        final ApprovalRequest saved = approvalRequestRepository.saveAndFlush(approval);
        logApprovalDecisionStep(saved, "APPROVAL_GRANTED", actor);

        eventPublisher.publishEvent(ApprovalResolvedEvent.builder()
                .approvalId(saved.getId())
                .agentType(saved.getAgentType())
                .status(ApprovalStatus.APPROVED)
                .runId(saved.getRunId())
                .tenantId(TenantContext.getCurrentTenant())
                .tenantSchema(tenantSchema)
                .build());

        log.info("AUDIT APPROVAL_APPROVED id={} agentType={} actor={} edited={}",
                saved.getId(), saved.getAgentType(), actor, saved.getReviewedPayload() != null);

        return agentMapper.toApprovalResponse(
                saved,
                resolveReviewerName(saved.getReviewedBy()),
                resolveTargetSummary(saved),
                null,
                null
        );
    }

    @Override
    @Transactional
    public ApprovalResponse reject(final String id, final ApprovalDecisionRequest request) {
        if (request == null || request.getNote() == null || request.getNote().isBlank()) {
            throw new InvalidRequestException("Rejection note is required");
        }
        final String tenantSchema = requireTenantSchema();
        final ApprovalRequest approval = findApprovalOrThrow(id);
        ensurePending(approval);

        final String actor = currentActor();
        approval.setStatus(ApprovalStatus.REJECTED);
        approval.setReviewedBy(actor);
        approval.setReviewedAt(LocalDateTime.now());
        approval.setReviewNote(request.getNote());

        final ApprovalRequest saved = approvalRequestRepository.saveAndFlush(approval);
        logApprovalDecisionStep(saved, "APPROVAL_REJECTED", actor);

        eventPublisher.publishEvent(ApprovalResolvedEvent.builder()
                .approvalId(saved.getId())
                .agentType(saved.getAgentType())
                .status(ApprovalStatus.REJECTED)
                .runId(saved.getRunId())
                .tenantId(TenantContext.getCurrentTenant())
                .tenantSchema(tenantSchema)
                .build());

        log.info("AUDIT APPROVAL_REJECTED id={} agentType={} actor={} note={}",
                saved.getId(), saved.getAgentType(), actor, request.getNote());

        return agentMapper.toApprovalResponse(
                saved,
                resolveReviewerName(saved.getReviewedBy()),
                resolveTargetSummary(saved),
                null,
                null
        );
    }

    private void logApprovalDecisionStep(
            final ApprovalRequest approval,
            final String stepName,
            final String actor) {
        if (approval.getRunId() == null) {
            return;
        }
        final int nextStep = agentRunLogRepository.findMaxStepNumberByRunId(approval.getRunId()) + 1;
        final JsonNode output = objectMapper.valueToTree(Map.of(
                "approvalId", approval.getId(),
                "decision", approval.getStatus().name(),
                "reviewedBy", actor,
                "edited", approval.getReviewedPayload() != null,
                "note", approval.getReviewNote() != null ? approval.getReviewNote() : ""
        ));
        agentRunService.logStep(
                approval.getRunId(),
                nextStep,
                stepName,
                approval.effectivePayload(),
                output,
                "SUCCESS",
                null,
                approval.getId()
        );
    }

    private void ensurePending(final ApprovalRequest approval) {
        if (approval.getStatus() != ApprovalStatus.PENDING) {
            throw new IllegalStateException(
                    "Approval request " + approval.getId() + " is already " + approval.getStatus());
        }
    }

    private ApprovalRequest findApprovalOrThrow(final String id) {
        return approvalRequestRepository.findByIdAndDeletedFalse(id)
                .orElseThrow(() -> new EntityNotFoundException("Approval request does not exist: " + id));
    }

    private String requireTenantSchema() {
        final String schema = TenantContext.getCurrentSchema();
        if (schema == null || schema.isBlank() || "public".equalsIgnoreCase(schema)) {
            throw new TenantResolutionException("Tenant schema is missing for approval operation");
        }
        return schema;
    }

    private String resolveReviewerName(final String reviewedBy) {
        if (reviewedBy == null || reviewedBy.isBlank()) {
            return null;
        }
        return userRepository.findByIdAndNotDeleted(reviewedBy)
                .map(u -> (u.getFirstName() + " " + u.getLastName()).trim())
                .orElse(reviewedBy);
    }

    private String resolveTargetSummary(final ApprovalRequest approval) {
        if (TARGET_TYPE_PURCHASE_ORDER.equals(approval.getTargetType()) && approval.getTargetId() != null) {
            return purchaseOrderRepository.findByIdAndDeletedFalse(approval.getTargetId())
                    .map(po -> "PO " + po.getReference() + " (" + po.getStatus() + ", "
                            + po.getTotal() + " " + po.getCurrency() + ")")
                    .orElse(null);
        }
        return null;
    }

    private String currentActor() {
        final Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated() && auth.getName() != null) {
            return auth.getName();
        }
        return "SYSTEM";
    }
}
