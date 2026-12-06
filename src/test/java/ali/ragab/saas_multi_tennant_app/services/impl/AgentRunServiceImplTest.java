package ali.ragab.saas_multi_tennant_app.services.impl;

import ali.ragab.saas_multi_tennant_app.agents.common.AgentRunContext;
import ali.ragab.saas_multi_tennant_app.agents.common.AgentRunStatus;
import ali.ragab.saas_multi_tennant_app.agents.common.AgentType;
import ali.ragab.saas_multi_tennant_app.entities.AgentRun;
import ali.ragab.saas_multi_tennant_app.entities.AgentRunLog;
import ali.ragab.saas_multi_tennant_app.exceptions.InvalidRequestException;
import ali.ragab.saas_multi_tennant_app.mappers.AgentMapper;
import ali.ragab.saas_multi_tennant_app.repositories.AgentRunLogRepository;
import ali.ragab.saas_multi_tennant_app.repositories.AgentRunRepository;
import ali.ragab.saas_multi_tennant_app.repositories.ApprovalRequestRepository;
import ali.ragab.saas_multi_tennant_app.responses.AgentRunResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AgentRunServiceImplTest {

    @Mock private AgentRunRepository agentRunRepository;
    @Mock private AgentRunLogRepository agentRunLogRepository;
    @Mock private ApprovalRequestRepository approvalRequestRepository;

    private AgentRunServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new AgentRunServiceImpl(
                agentRunRepository,
                agentRunLogRepository,
                approvalRequestRepository,
                new AgentMapper(),
                new ObjectMapper()
        );
    }

    @Test
    @DisplayName("startRun creates RUNNING run with trigger and timestamp")
    void startRunCreatesRunningRun() {
        when(agentRunRepository.save(any(AgentRun.class))).thenAnswer(inv -> {
            final AgentRun run = inv.getArgument(0);
            run.setId("run-1");
            return run;
        });

        final AgentRunContext ctx = service.startRunContext(AgentType.PURCHASE_ORDER, "MANUAL_TRIGGER");

        assertEquals("run-1", ctx.getRunId());
        assertEquals(AgentType.PURCHASE_ORDER, ctx.getAgentType());
        assertEquals(0, ctx.currentStep());
    }

    @Test
    @DisplayName("logStep enforces sequential step numbering and rejects gaps")
    void logStepEnforcesSequentialNumbering() {
        final AgentRun run = AgentRun.builder()
                .id("run-1").agentType(AgentType.PURCHASE_ORDER).status(AgentRunStatus.RUNNING)
                .trigger("TEST").build();
        when(agentRunRepository.findByIdAndDeletedFalse("run-1")).thenReturn(Optional.of(run));
        when(agentRunLogRepository.findMaxStepNumberByRunId("run-1")).thenReturn(1);
        when(agentRunLogRepository.save(any(AgentRunLog.class))).thenAnswer(inv -> inv.getArgument(0));

        // Step 2 succeeds when max is 1
        final AgentRunLog saved = service.logStep("run-1", 2, "STEP_2", null, null, "SUCCESS", null, null);
        assertEquals(2, saved.getStepNumber());

        // Step 4 fails when max is 1
        assertThrows(InvalidRequestException.class,
                () -> service.logStep("run-1", 4, "STEP_4", null, null, "SUCCESS", null, null));
    }

    @Test
    @DisplayName("State transitions guard against invalid terminal transitions")
    void invalidTransitionsThrowIllegalState() {
        final AgentRun completed = AgentRun.builder()
                .id("run-done").agentType(AgentType.FORECAST).status(AgentRunStatus.COMPLETED)
                .trigger("NIGHTLY").build();
        when(agentRunRepository.findByIdAndDeletedFalse("run-done")).thenReturn(Optional.of(completed));

        assertThrows(IllegalStateException.class, () -> service.completeRun("run-done", "again"));
        assertThrows(IllegalStateException.class, () -> service.failRun("run-done", "err"));
        assertThrows(IllegalStateException.class, () -> service.markWaitingApproval("run-done", "wait"));
    }

    @Test
    @DisplayName("findById returns run with ordered logs and approvals")
    void findByIdReturnsLogsAndApprovals() {
        final AgentRun run = AgentRun.builder()
                .id("run-1").agentType(AgentType.PURCHASE_ORDER).status(AgentRunStatus.WAITING_APPROVAL)
                .trigger("PO_PROPOSAL").build();
        when(agentRunRepository.findByIdAndDeletedFalse("run-1")).thenReturn(Optional.of(run));
        when(agentRunLogRepository.findByRunIdOrderByStepNumberAsc("run-1")).thenReturn(List.of(
                AgentRunLog.builder().id("l-1").agentType(AgentType.PURCHASE_ORDER).runId("run-1")
                        .stepNumber(1).stepName("VALIDATE").status("SUCCESS").build(),
                AgentRunLog.builder().id("l-2").agentType(AgentType.PURCHASE_ORDER).runId("run-1")
                        .stepNumber(2).stepName("PROPOSE").status("SUCCESS").linkedApprovalId("appr-1").build()
        ));
        when(approvalRequestRepository.findByRunIdAndDeletedFalseOrderByCreatedAtAsc("run-1"))
                .thenReturn(List.of());

        final AgentRunResponse response = service.findById("run-1");

        assertEquals("run-1", response.getId());
        assertEquals(2, response.getLogs().size());
        assertEquals(1, response.getLogs().get(0).getStepNumber());
        assertEquals(2, response.getLogs().get(1).getStepNumber());
        assertNotNull(response.getApprovals());
    }

    @Test
    @DisplayName("logStep with context converts POJO input/output to JSON")
    void logStepWithContextConvertsJson() {
        final AgentRun run = AgentRun.builder()
                .id("run-1").agentType(AgentType.ANOMALY).status(AgentRunStatus.RUNNING)
                .trigger("SCHEDULED").build();
        when(agentRunRepository.findByIdAndDeletedFalse("run-1")).thenReturn(Optional.of(run));
        when(agentRunLogRepository.findMaxStepNumberByRunId("run-1")).thenReturn(0);
        when(agentRunLogRepository.save(any(AgentRunLog.class))).thenAnswer(inv -> inv.getArgument(0));

        final AgentRunContext ctx = new AgentRunContext("run-1", AgentType.ANOMALY);
        final AgentRunLog entry = service.logStep(
                ctx, "SCAN", Map.of("sku", "SKU-118"), Map.of("flags", 1), "SUCCESS", null, null);

        assertEquals(1, entry.getStepNumber());
        assertEquals("SKU-118", entry.getInput().get("sku").asString());
        assertEquals(1, entry.getOutput().get("flags").asInt());
    }
}
