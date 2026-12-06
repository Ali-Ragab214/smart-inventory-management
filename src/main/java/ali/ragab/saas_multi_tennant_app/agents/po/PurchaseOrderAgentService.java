package ali.ragab.saas_multi_tennant_app.agents.po;

import ali.ragab.saas_multi_tennant_app.agents.common.AgentRunContext;
import ali.ragab.saas_multi_tennant_app.agents.common.AgentType;
import ali.ragab.saas_multi_tennant_app.entities.ApprovalRequest;
import ali.ragab.saas_multi_tennant_app.entities.Product;
import ali.ragab.saas_multi_tennant_app.entities.Vendor;
import ali.ragab.saas_multi_tennant_app.exceptions.ConflictException;
import ali.ragab.saas_multi_tennant_app.exceptions.InvalidRequestException;
import ali.ragab.saas_multi_tennant_app.repositories.ProductRepository;
import ali.ragab.saas_multi_tennant_app.repositories.VendorRepository;
import ali.ragab.saas_multi_tennant_app.requests.PurchaseOrderLineRequest;
import ali.ragab.saas_multi_tennant_app.requests.PurchaseOrderRequest;
import ali.ragab.saas_multi_tennant_app.responses.ApprovalResponse;
import ali.ragab.saas_multi_tennant_app.services.AgentRunService;
import ali.ragab.saas_multi_tennant_app.services.ApprovalService;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * PO Agent orchestration that enforces HITL approval before any PurchaseOrder is created.
 * Every execution starts an AgentRun, logs steps to AgentRunLog, and creates a PENDING
 * ApprovalRequest while keeping the run in WAITING_APPROVAL status.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class PurchaseOrderAgentService {

    private static final String TARGET_TYPE_PO = "PURCHASE_ORDER";

    private final AgentRunService agentRunService;
    private final ApprovalService approvalService;
    private final VendorRepository vendorRepository;
    private final ProductRepository productRepository;
    private final ObjectMapper objectMapper;

    @Transactional
    public ApprovalResponse proposePurchaseOrder(final PurchaseOrderRequest request, final String trigger) {
        final String effectiveTrigger = (trigger != null && !trigger.isBlank()) ? trigger : "PO_PROPOSAL";
        final AgentRunContext ctx = agentRunService.startRunContext(AgentType.PURCHASE_ORDER, effectiveTrigger);

        try {
            final Vendor vendor = validateProposal(request);
            agentRunService.logStep(
                    ctx,
                    "VALIDATE_PROPOSAL",
                    request,
                    Map.of("vendorId", vendor.getId(), "vendorName", vendor.getName(),
                            "lineCount", request.getLines().size()),
                    "SUCCESS",
                    null,
                    null
            );

            final JsonNode payload = objectMapper.valueToTree(request);
            final int approvalStep = ctx.currentStep() + 1;
            final ApprovalRequest approval = approvalService.createApproval(
                    AgentType.PURCHASE_ORDER,
                    ctx.getRunId(),
                    approvalStep,
                    payload,
                    request.getReasoning(),
                    TARGET_TYPE_PO,
                    null
            );

            agentRunService.logStep(
                    ctx,
                    "CREATE_APPROVAL_REQUEST",
                    payload,
                    Map.of("approvalId", approval.getId(), "status", approval.getStatus().name()),
                    "SUCCESS",
                    null,
                    approval.getId()
            );

            agentRunService.markWaitingApproval(
                    ctx.getRunId(),
                    "Waiting for manager approval on PO proposal " + approval.getId());

            log.info("PO Agent proposed purchase order via ApprovalRequest {} (runId={})",
                    approval.getId(), ctx.getRunId());
            return approvalService.findById(approval.getId());
        } catch (final RuntimeException ex) {
            agentRunService.logStep(
                    ctx,
                    "PROPOSAL_FAILED",
                    request,
                    null,
                    "FAILED",
                    ex.getMessage(),
                    null
            );
            agentRunService.failRun(ctx.getRunId(), ex.getMessage());
            throw ex;
        }
    }

    private Vendor validateProposal(final PurchaseOrderRequest request) {
        if (request == null || request.getLines() == null || request.getLines().isEmpty()) {
            throw new InvalidRequestException("Purchase order proposal requires at least one line");
        }
        final Vendor vendor = vendorRepository.findByIdAndDeletedFalse(request.getVendorId())
                .orElseThrow(() -> new EntityNotFoundException("Vendor does not exist"));
        if (!Boolean.TRUE.equals(vendor.getActive())) {
            throw new ConflictException("Cannot propose purchase order for an inactive vendor");
        }

        final Set<String> seenProducts = new HashSet<>();
        for (final PurchaseOrderLineRequest line : request.getLines()) {
            if (!seenProducts.add(line.getProductId())) {
                throw new InvalidRequestException("Duplicate product in proposal: " + line.getProductId());
            }
            final Product product = productRepository.findByIdAndDeletedFalse(line.getProductId())
                    .orElseThrow(() -> new EntityNotFoundException("Product does not exist: " + line.getProductId()));
            if (!Boolean.TRUE.equals(product.getActive())) {
                throw new ConflictException("Cannot propose inactive product: " + product.getReference());
            }
        }
        return vendor;
    }
}
