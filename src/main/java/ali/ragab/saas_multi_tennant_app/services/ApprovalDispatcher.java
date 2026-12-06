package ali.ragab.saas_multi_tennant_app.services;

import ali.ragab.saas_multi_tennant_app.agents.common.ApprovalHandler;
import ali.ragab.saas_multi_tennant_app.agents.common.ApprovalResolvedEvent;
import ali.ragab.saas_multi_tennant_app.agents.common.ApprovalStatus;
import ali.ragab.saas_multi_tennant_app.config.TenantContext;
import ali.ragab.saas_multi_tennant_app.config.TenantSchemaName;
import ali.ragab.saas_multi_tennant_app.entities.ApprovalRequest;
import ali.ragab.saas_multi_tennant_app.repositories.AgentRunLogRepository;
import ali.ragab.saas_multi_tennant_app.repositories.ApprovalRequestRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;

@Component
@Slf4j
public class ApprovalDispatcher {

    private final List<ApprovalHandler> handlers;
    private final ApprovalRequestRepository approvalRequestRepository;
    private final AgentRunLogRepository agentRunLogRepository;
    private final AgentRunService agentRunService;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate requiresNewTx;

    public ApprovalDispatcher(
            final List<ApprovalHandler> handlers,
            final ApprovalRequestRepository approvalRequestRepository,
            final AgentRunLogRepository agentRunLogRepository,
            final AgentRunService agentRunService,
            final ObjectMapper objectMapper,
            final PlatformTransactionManager transactionManager) {
        this.handlers = handlers;
        this.approvalRequestRepository = approvalRequestRepository;
        this.agentRunLogRepository = agentRunLogRepository;
        this.agentRunService = agentRunService;
        this.objectMapper = objectMapper;
        this.requiresNewTx = new TransactionTemplate(transactionManager);
        this.requiresNewTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onApprovalResolved(final ApprovalResolvedEvent event) {
        final String prevTenant = TenantContext.getCurrentTenant();
        final String prevSchema = TenantContext.getCurrentSchema();
        try {
            final String validatedSchema = TenantSchemaName.validateTenantSchema(event.getTenantSchema());
            TenantContext.setCurrentTenant(event.getTenantId());
            TenantContext.setCurrentSchema(validatedSchema);

            dispatchInTenantContext(event);
        } catch (final Exception ex) {
            log.error("Failed to propagate tenant context for approval event {}", event.getApprovalId(), ex);
            throw ex;
        } finally {
            restoreTenantContext(prevTenant, prevSchema);
        }
    }

    private void dispatchInTenantContext(final ApprovalResolvedEvent event) {
        final ApprovalHandler handler = handlers.stream()
                .filter(h -> h.supports(event.getAgentType()))
                .findFirst()
                .orElse(null);

        if (handler == null) {
            final String msg = "No ApprovalHandler registered for agentType " + event.getAgentType();
            log.error("Approval {} dispatch failed: {}", event.getApprovalId(), msg);
            recordFailure(event, msg);
            return;
        }

        try {
            requiresNewTx.executeWithoutResult(status -> {
                final ApprovalRequest approval = approvalRequestRepository
                        .findByIdAndDeletedFalse(event.getApprovalId())
                        .orElseThrow(() -> new IllegalStateException(
                                "ApprovalRequest not found after commit: " + event.getApprovalId()));
                handler.handle(approval);
                approval.setProcessed(true);
                approval.setProcessingError(null);
                approvalRequestRepository.save(approval);
            });
            recordSuccess(event);
        } catch (final Exception ex) {
            final String errorMsg = extractErrorMessage(ex);
            log.error("Handler execution failed for approval {} (agentType={}): {}",
                    event.getApprovalId(), event.getAgentType(), errorMsg, ex);
            recordFailure(event, errorMsg);
        }
    }

    private void recordSuccess(final ApprovalResolvedEvent event) {
        if (event.getRunId() == null) {
            return;
        }
        try {
            final int nextStep = agentRunLogRepository.findMaxStepNumberByRunId(event.getRunId()) + 1;
            final JsonNode output = objectMapper.valueToTree(Map.of(
                    "approvalId", event.getApprovalId(),
                    "status", event.getStatus().name(),
                    "processed", true
            ));
            agentRunService.logStep(
                    event.getRunId(),
                    nextStep,
                    "HANDLER_EXECUTED",
                    null,
                    output,
                    "SUCCESS",
                    null,
                    event.getApprovalId()
            );
            final String summary = event.getStatus() == ApprovalStatus.APPROVED
                    ? "Approval processed successfully"
                    : "Approval rejected and processed";
            agentRunService.completeRun(event.getRunId(), summary);
        } catch (final Exception logEx) {
            log.error("Failed to record handler success audit for run {}", event.getRunId(), logEx);
        }
    }

    private void recordFailure(final ApprovalResolvedEvent event, final String errorMessage) {
        try {
            requiresNewTx.executeWithoutResult(status -> {
                approvalRequestRepository.findByIdAndDeletedFalse(event.getApprovalId())
                        .ifPresent(approval -> {
                            approval.setProcessed(false);
                            approval.setProcessingError(errorMessage);
                            approvalRequestRepository.save(approval);
                        });
            });
        } catch (final Exception updateEx) {
            log.error("Failed to persist processingError for approval {}", event.getApprovalId(), updateEx);
        }

        if (event.getRunId() != null) {
            try {
                final int nextStep = agentRunLogRepository.findMaxStepNumberByRunId(event.getRunId()) + 1;
                agentRunService.logStep(
                        event.getRunId(),
                        nextStep,
                        "HANDLER_FAILED",
                        null,
                        null,
                        "FAILED",
                        errorMessage,
                        event.getApprovalId()
                );
                agentRunService.failRun(event.getRunId(), errorMessage);
            } catch (final Exception runEx) {
                log.error("Failed to record handler failure in AgentRunLog for run {}", event.getRunId(), runEx);
            }
        }
    }

    private void restoreTenantContext(final String prevTenant, final String prevSchema) {
        if (prevTenant == null && prevSchema == null) {
            TenantContext.clearCurrentTenant();
        } else {
            TenantContext.setCurrentTenant(prevTenant);
            TenantContext.setCurrentSchema(prevSchema);
        }
    }

    private String extractErrorMessage(final Throwable ex) {
        final String msg = ex.getMessage();
        return (msg != null && !msg.isBlank()) ? msg : ex.getClass().getSimpleName();
    }
}
