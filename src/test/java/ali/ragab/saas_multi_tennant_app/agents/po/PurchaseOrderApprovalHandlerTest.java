package ali.ragab.saas_multi_tennant_app.agents.po;

import ali.ragab.saas_multi_tennant_app.agents.common.AgentType;
import ali.ragab.saas_multi_tennant_app.agents.common.ApprovalStatus;
import ali.ragab.saas_multi_tennant_app.entities.ApprovalRequest;
import ali.ragab.saas_multi_tennant_app.entities.PurchaseOrderSource;
import ali.ragab.saas_multi_tennant_app.entities.PurchaseOrderStatus;
import ali.ragab.saas_multi_tennant_app.requests.PurchaseOrderRequest;
import ali.ragab.saas_multi_tennant_app.responses.PurchaseOrderResponse;
import ali.ragab.saas_multi_tennant_app.services.PurchaseOrderService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PurchaseOrderApprovalHandlerTest {

    @Mock private PurchaseOrderService purchaseOrderService;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private PurchaseOrderApprovalHandler handler;

    @BeforeEach
    void setUp() {
        handler = new PurchaseOrderApprovalHandler(purchaseOrderService, objectMapper);
    }

    @Test
    @DisplayName("supports returns true only for PURCHASE_ORDER")
    void supportsPurchaseOrderOnly() {
        assertTrue(handler.supports(AgentType.PURCHASE_ORDER));
        assertFalse(handler.supports(AgentType.FORECAST));
        assertFalse(handler.supports(AgentType.ANOMALY));
    }

    @Test
    @DisplayName("Approved proposal uses reviewedPayload when present and creates + approves AGENT PO")
    void approvedProposalUsesReviewedPayload() {
        final JsonNode original = objectMapper.readTree(
                "{\"vendorId\":\"v-1\",\"lines\":[{\"productId\":\"p-1\",\"quantity\":10,\"unitPrice\":5.00}]}");
        final JsonNode edited = objectMapper.readTree(
                "{\"vendorId\":\"v-1\",\"lines\":[{\"productId\":\"p-1\",\"quantity\":25,\"unitPrice\":4.50}]}");

        final ApprovalRequest approval = ApprovalRequest.builder()
                .id("appr-1")
                .agentType(AgentType.PURCHASE_ORDER)
                .status(ApprovalStatus.APPROVED)
                .payload(original)
                .reviewedPayload(edited)
                .reasoning("Low stock on SKU-1")
                .build();

        when(purchaseOrderService.create(any(PurchaseOrderRequest.class), eq(PurchaseOrderSource.AGENT)))
                .thenReturn(PurchaseOrderResponse.builder()
                        .id("po-99").reference("PO-2026-000099").status(PurchaseOrderStatus.DRAFT).build());

        handler.handle(approval);

        final ArgumentCaptor<PurchaseOrderRequest> reqCaptor = ArgumentCaptor.forClass(PurchaseOrderRequest.class);
        verify(purchaseOrderService).create(reqCaptor.capture(), eq(PurchaseOrderSource.AGENT));
        assertEquals(25, reqCaptor.getValue().getLines().get(0).getQuantity());
        assertEquals("Low stock on SKU-1", reqCaptor.getValue().getReasoning());

        verify(purchaseOrderService).approve("po-99", "appr-1");
        assertEquals("PURCHASE_ORDER", approval.getTargetType());
        assertEquals("po-99", approval.getTargetId());
    }

    @Test
    @DisplayName("Rejected proposal does not create a PurchaseOrder")
    void rejectedProposalCreatesNoPo() {
        final ApprovalRequest approval = ApprovalRequest.builder()
                .id("appr-2")
                .agentType(AgentType.PURCHASE_ORDER)
                .status(ApprovalStatus.REJECTED)
                .payload(objectMapper.readTree("{\"vendorId\":\"v-1\",\"lines\":[]}"))
                .reviewNote("Budget frozen")
                .build();

        handler.handle(approval);

        verifyNoInteractions(purchaseOrderService);
    }

    @Test
    @DisplayName("Rejected existing PO delegates to rejectApproval")
    void rejectedExistingPoCallsRejectApproval() {
        final ApprovalRequest approval = ApprovalRequest.builder()
                .id("appr-3")
                .agentType(AgentType.PURCHASE_ORDER)
                .status(ApprovalStatus.REJECTED)
                .targetType("PURCHASE_ORDER")
                .targetId("po-existing")
                .reviewNote("Wrong vendor")
                .build();

        handler.handle(approval);

        verify(purchaseOrderService).rejectApproval("po-existing", "Wrong vendor");
    }
}
