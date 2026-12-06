package ali.ragab.saas_multi_tennant_app.agents.po;

import ali.ragab.saas_multi_tennant_app.agents.common.AgentType;
import ali.ragab.saas_multi_tennant_app.agents.common.ApprovalHandler;
import ali.ragab.saas_multi_tennant_app.agents.common.ApprovalStatus;
import ali.ragab.saas_multi_tennant_app.entities.ApprovalRequest;
import ali.ragab.saas_multi_tennant_app.entities.PurchaseOrderSource;
import ali.ragab.saas_multi_tennant_app.requests.PurchaseOrderRequest;
import ali.ragab.saas_multi_tennant_app.responses.PurchaseOrderResponse;
import ali.ragab.saas_multi_tennant_app.services.PurchaseOrderService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Component
@RequiredArgsConstructor
@Slf4j
public class PurchaseOrderApprovalHandler implements ApprovalHandler {

    private static final String TARGET_TYPE_PO = "PURCHASE_ORDER";

    private final PurchaseOrderService purchaseOrderService;
    private final ObjectMapper objectMapper;

    @Override
    public boolean supports(final AgentType agentType) {
        return agentType == AgentType.PURCHASE_ORDER;
    }

    @Override
    public void handle(final ApprovalRequest approvalRequest) {
        if (approvalRequest.getStatus() == ApprovalStatus.APPROVED) {
            handleApproved(approvalRequest);
        } else if (approvalRequest.getStatus() == ApprovalStatus.REJECTED) {
            handleRejected(approvalRequest);
        }
    }

    private void handleApproved(final ApprovalRequest approvalRequest) {
        final String existingPoId = approvalRequest.getTargetId();
        if (existingPoId != null && !existingPoId.isBlank()) {
            if (approvalRequest.getReviewedPayload() != null && !approvalRequest.getReviewedPayload().isNull()) {
                throw new IllegalStateException(
                        "Editing payload is not supported for already-created PurchaseOrder " + existingPoId);
            }
            purchaseOrderService.approve(existingPoId, approvalRequest.getId());
            log.info("Approved existing PurchaseOrder {} from ApprovalRequest {}",
                    existingPoId, approvalRequest.getId());
            return;
        }

        final JsonNode effectivePayload = approvalRequest.effectivePayload();
        final PurchaseOrderRequest poRequest = objectMapper.treeToValue(
                effectivePayload, PurchaseOrderRequest.class);
        if ((poRequest.getReasoning() == null || poRequest.getReasoning().isBlank())
                && approvalRequest.getReasoning() != null) {
            poRequest.setReasoning(approvalRequest.getReasoning());
        }

        final PurchaseOrderResponse created = purchaseOrderService.create(poRequest, PurchaseOrderSource.AGENT);
        purchaseOrderService.approve(created.getId(), approvalRequest.getId());

        approvalRequest.setTargetType(TARGET_TYPE_PO);
        approvalRequest.setTargetId(created.getId());

        log.info("Created and approved PurchaseOrder {} ({}) from ApprovalRequest {}",
                created.getId(), created.getReference(), approvalRequest.getId());
    }

    private void handleRejected(final ApprovalRequest approvalRequest) {
        final String existingPoId = approvalRequest.getTargetId();
        if (existingPoId != null && !existingPoId.isBlank()) {
            final String reason = (approvalRequest.getReviewNote() != null
                    && !approvalRequest.getReviewNote().isBlank())
                    ? approvalRequest.getReviewNote()
                    : "Rejected";
            purchaseOrderService.rejectApproval(existingPoId, reason);
            log.info("Rejected existing PurchaseOrder {} from ApprovalRequest {}",
                    existingPoId, approvalRequest.getId());
            return;
        }

        log.info("PurchaseOrder proposal {} rejected; no PurchaseOrder created", approvalRequest.getId());
    }
}
