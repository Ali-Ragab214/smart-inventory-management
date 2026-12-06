package ali.ragab.saas_multi_tennant_app.services.impl;

import ali.ragab.saas_multi_tennant_app.agents.common.AgentType;
import ali.ragab.saas_multi_tennant_app.agents.common.ApprovalResolvedEvent;
import ali.ragab.saas_multi_tennant_app.agents.common.ApprovalStatus;
import ali.ragab.saas_multi_tennant_app.config.TenantContext;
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
import ali.ragab.saas_multi_tennant_app.responses.ApprovalResponse;
import ali.ragab.saas_multi_tennant_app.services.AgentRunService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ApprovalServiceImplTest {

    @Mock private ApprovalRequestRepository approvalRequestRepository;
    @Mock private AgentRunRepository agentRunRepository;
    @Mock private AgentRunLogRepository agentRunLogRepository;
    @Mock private PurchaseOrderRepository purchaseOrderRepository;
    @Mock private UserRepository userRepository;
    @Mock private AgentRunService agentRunService;
    @Mock private ApplicationEventPublisher eventPublisher;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private ApprovalServiceImpl service;

    @BeforeEach
    void setUp() {
        TenantContext.setCurrentTenant("t-1");
        TenantContext.setCurrentSchema("tenant_acme");
        service = new ApprovalServiceImpl(
                approvalRequestRepository,
                agentRunRepository,
                agentRunLogRepository,
                purchaseOrderRepository,
                userRepository,
                agentRunService,
                new AgentMapper(),
                eventPublisher,
                objectMapper
        );
    }

    @AfterEach
    void tearDown() {
        TenantContext.clearCurrentTenant();
    }

    @Test
    @DisplayName("createApproval rejects duplicate PENDING approval for same runId and stepNumber")
    void createApprovalRejectsDuplicatePending() {
        final JsonNode payload = objectMapper.readTree("{\"vendorId\":\"v-1\"}");
        when(approvalRequestRepository.existsByRunIdAndStepNumberAndStatusAndDeletedFalse(
                "run-1", 2, ApprovalStatus.PENDING)).thenReturn(true);

        assertThrows(ConflictException.class, () -> service.createApproval(
                AgentType.PURCHASE_ORDER, "run-1", 2, payload, "Low stock", "PURCHASE_ORDER", null));
    }

    @Test
    @DisplayName("approve saves reviewedPayload, logs step, and publishes ApprovalResolvedEvent")
    void approveWithEditsPublishesEvent() {
        final JsonNode original = objectMapper.readTree("{\"quantity\":10}");
        final JsonNode edited = objectMapper.readTree("{\"quantity\":20}");
        final ApprovalRequest existing = ApprovalRequest.builder()
                .id("appr-1").agentType(AgentType.PURCHASE_ORDER).runId("run-1").stepNumber(2)
                .payload(original).status(ApprovalStatus.PENDING).processed(false).build();

        when(approvalRequestRepository.findByIdAndDeletedFalse("appr-1")).thenReturn(Optional.of(existing));
        when(approvalRequestRepository.saveAndFlush(any(ApprovalRequest.class))).thenAnswer(inv -> inv.getArgument(0));
        when(agentRunLogRepository.findMaxStepNumberByRunId("run-1")).thenReturn(2);

        final ApprovalResponse res = service.approve("appr-1",
                ApprovalDecisionRequest.builder().editedPayload(edited).note("Adjusted qty").build());

        assertEquals(ApprovalStatus.APPROVED, res.getStatus());
        assertEquals(edited, res.getReviewedPayload());
        assertEquals(edited, existing.effectivePayload());
        assertEquals("Adjusted qty", res.getReviewNote());

        final ArgumentCaptor<ApprovalResolvedEvent> eventCaptor = ArgumentCaptor.forClass(ApprovalResolvedEvent.class);
        verify(eventPublisher).publishEvent(eventCaptor.capture());
        assertEquals("appr-1", eventCaptor.getValue().getApprovalId());
        assertEquals(ApprovalStatus.APPROVED, eventCaptor.getValue().getStatus());
        assertEquals("tenant_acme", eventCaptor.getValue().getTenantSchema());
    }

    @Test
    @DisplayName("Double approve or double reject throws IllegalStateException (409)")
    void doubleDecisionThrowsIllegalState() {
        final ApprovalRequest approved = ApprovalRequest.builder()
                .id("appr-1").agentType(AgentType.PURCHASE_ORDER)
                .payload(objectMapper.readTree("{}")).status(ApprovalStatus.APPROVED).build();
        when(approvalRequestRepository.findByIdAndDeletedFalse("appr-1")).thenReturn(Optional.of(approved));

        assertThrows(IllegalStateException.class,
                () -> service.approve("appr-1", new ApprovalDecisionRequest()));
        assertThrows(IllegalStateException.class,
                () -> service.reject("appr-1", ApprovalDecisionRequest.builder().note("Too late").build()));
        verifyNoInteractions(eventPublisher);
    }

    @Test
    @DisplayName("reject requires non-blank note")
    void rejectRequiresNote() {
        assertThrows(InvalidRequestException.class,
                () -> service.reject("appr-1", ApprovalDecisionRequest.builder().note("  ").build()));
    }

    @Test
    @DisplayName("approve fails closed when tenant schema is missing")
    void approveFailsClosedWithoutTenantSchema() {
        TenantContext.clearCurrentTenant();
        assertThrows(TenantResolutionException.class,
                () -> service.approve("appr-1", new ApprovalDecisionRequest()));
    }

    @Test
    @DisplayName("approve rejects editedPayload when targetId is already set")
    void approveRejectsEditedPayloadForExistingTarget() {
        final ApprovalRequest existingTarget = ApprovalRequest.builder()
                .id("appr-po").agentType(AgentType.PURCHASE_ORDER)
                .targetType("PURCHASE_ORDER").targetId("po-1")
                .payload(objectMapper.readTree("{\"purchaseOrderId\":\"po-1\"}"))
                .status(ApprovalStatus.PENDING).build();
        when(approvalRequestRepository.findByIdAndDeletedFalse("appr-po")).thenReturn(Optional.of(existingTarget));

        assertThrows(InvalidRequestException.class, () -> service.approve("appr-po",
                ApprovalDecisionRequest.builder()
                        .editedPayload(objectMapper.readTree("{\"quantity\":99}"))
                        .build()));
        verify(approvalRequestRepository, never()).saveAndFlush(any());
        verifyNoInteractions(eventPublisher);
    }
}
