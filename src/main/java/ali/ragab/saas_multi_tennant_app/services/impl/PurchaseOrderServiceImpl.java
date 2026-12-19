package ali.ragab.saas_multi_tennant_app.services.impl;

import ali.ragab.saas_multi_tennant_app.agents.common.AgentRunContext;
import ali.ragab.saas_multi_tennant_app.agents.common.AgentType;
import ali.ragab.saas_multi_tennant_app.agents.common.ApprovalStatus;
import ali.ragab.saas_multi_tennant_app.common.PageResponse;
import ali.ragab.saas_multi_tennant_app.entities.ApprovalRequest;
import ali.ragab.saas_multi_tennant_app.entities.Product;
import ali.ragab.saas_multi_tennant_app.entities.PurchaseOrder;
import ali.ragab.saas_multi_tennant_app.config.TenantContext;
import ali.ragab.saas_multi_tennant_app.events.KnowledgePurchaseOrderFinalizedEvent;
import ali.ragab.saas_multi_tennant_app.entities.PurchaseOrderLine;
import ali.ragab.saas_multi_tennant_app.entities.PurchaseOrderSource;
import ali.ragab.saas_multi_tennant_app.entities.PurchaseOrderStatus;
import ali.ragab.saas_multi_tennant_app.entities.Vendor;
import ali.ragab.saas_multi_tennant_app.entities.VendorProduct;
import ali.ragab.saas_multi_tennant_app.exceptions.ConflictException;
import ali.ragab.saas_multi_tennant_app.exceptions.InvalidRequestException;
import ali.ragab.saas_multi_tennant_app.mappers.PurchaseOrderMapper;
import ali.ragab.saas_multi_tennant_app.repositories.ApprovalRequestRepository;
import ali.ragab.saas_multi_tennant_app.repositories.ProductRepository;
import ali.ragab.saas_multi_tennant_app.repositories.PurchaseOrderLineRepository;
import ali.ragab.saas_multi_tennant_app.repositories.PurchaseOrderRepository;
import ali.ragab.saas_multi_tennant_app.repositories.VendorProductRepository;
import ali.ragab.saas_multi_tennant_app.repositories.VendorRepository;
import ali.ragab.saas_multi_tennant_app.requests.NegotiatePurchaseOrderRequest;
import ali.ragab.saas_multi_tennant_app.requests.PurchaseOrderLineRequest;
import ali.ragab.saas_multi_tennant_app.requests.PurchaseOrderRequest;
import ali.ragab.saas_multi_tennant_app.responses.PurchaseOrderActionResponse;
import ali.ragab.saas_multi_tennant_app.responses.PurchaseOrderPriceHistoryResponse;
import ali.ragab.saas_multi_tennant_app.responses.PurchaseOrderResponse;
import ali.ragab.saas_multi_tennant_app.responses.PurchaseOrderSummaryResponse;
import ali.ragab.saas_multi_tennant_app.responses.VendorPriceHistoryResponse;
import ali.ragab.saas_multi_tennant_app.services.AgentRunService;
import ali.ragab.saas_multi_tennant_app.services.ApprovalService;
import ali.ragab.saas_multi_tennant_app.services.PurchaseOrderNumberGenerator;
import ali.ragab.saas_multi_tennant_app.services.PurchaseOrderService;
import jakarta.persistence.EntityNotFoundException;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
@RequiredArgsConstructor
@Slf4j
public class PurchaseOrderServiceImpl implements PurchaseOrderService {

    private static final List<PurchaseOrderStatus> HISTORICAL_PRICE_STATUSES = List.of(
            PurchaseOrderStatus.APPROVED,
            PurchaseOrderStatus.FINALIZED
    );

    private final PurchaseOrderRepository purchaseOrderRepository;
    private final PurchaseOrderLineRepository purchaseOrderLineRepository;
    private final VendorRepository vendorRepository;
    private final ProductRepository productRepository;
    private final VendorProductRepository vendorProductRepository;
    private final PurchaseOrderNumberGenerator numberGenerator;
    private final PurchaseOrderMapper purchaseOrderMapper;
    private final AgentRunService agentRunService;
    private final ApprovalService approvalService;
    private final ApprovalRequestRepository approvalRequestRepository;
    private final ObjectMapper objectMapper;
    private final ApplicationEventPublisher eventPublisher;

    @Override
    @Transactional(readOnly = true)
    public PageResponse<PurchaseOrderSummaryResponse> findAll(
            final PurchaseOrderStatus status, final String vendorId, final int page, final int size) {
        final PageRequest pageRequest = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt"));
        final Specification<PurchaseOrder> spec = (root, query, cb) -> {
            final List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.isFalse(root.get("deleted")));
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            if (vendorId != null && !vendorId.isBlank()) {
                predicates.add(cb.equal(root.get("vendor").get("id"), vendorId));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
        final Page<PurchaseOrder> orders = purchaseOrderRepository.findAll(spec, pageRequest);
        return PageResponse.of(orders.map(purchaseOrderMapper::toSummaryResponse));
    }

    @Override
    @Transactional(readOnly = true)
    public PurchaseOrderResponse findById(final String id) {
        return purchaseOrderMapper.toResponse(findPoOrThrow(id));
    }

    @Override
    @Transactional
    public PurchaseOrderResponse create(final PurchaseOrderRequest request) {
        return create(request, PurchaseOrderSource.MANUAL);
    }

    @Override
    @Transactional
    public PurchaseOrderResponse create(final PurchaseOrderRequest request, final PurchaseOrderSource source) {
        final List<String> requestedProductIds = request.getLines().stream()
                .map(PurchaseOrderLineRequest::getProductId).distinct().sorted().toList();
        final List<Product> lockedProducts = new ArrayList<>();
        for (final String productId : requestedProductIds) {
            lockedProducts.add(productRepository.findByIdAndDeletedFalseForUpdate(productId)
                    .orElseThrow(() -> new EntityNotFoundException("One or more products do not exist")));
        }
        final Vendor vendor = vendorRepository.findByIdAndDeletedFalseForUpdate(request.getVendorId())
                .orElseThrow(() -> new EntityNotFoundException("Vendor does not exist"));
        if (!Boolean.TRUE.equals(vendor.getActive())) {
            throw new ConflictException("Cannot create purchase order for an inactive vendor");
        }

        final String currency = (request.getCurrency() != null && !request.getCurrency().isBlank())
                ? request.getCurrency()
                : vendor.getCurrency();

        final PurchaseOrder po = PurchaseOrder.builder()
                .reference(numberGenerator.nextReference())
                .vendor(vendor)
                .status(PurchaseOrderStatus.DRAFT)
                .source(source != null ? source : PurchaseOrderSource.MANUAL)
                .currency(currency)
                .expectedDeliveryDate(request.getExpectedDeliveryDate())
                .notes(request.getNotes())
                .reasoning(request.getReasoning())
                .subtotal(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP))
                .total(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP))
                .build();

        final Set<String> seenProductIds = new HashSet<>();
        BigDecimal subtotal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

        for (final PurchaseOrderLineRequest lineReq : request.getLines()) {
            if (!seenProductIds.add(lineReq.getProductId())) {
                throw new InvalidRequestException("Duplicate product in purchase order lines: " + lineReq.getProductId());
            }

            final Product product = lockedProducts.stream()
                    .filter(candidate -> candidate.getId().equals(lineReq.getProductId())).findFirst()
                    .orElseThrow(() -> new EntityNotFoundException("Product does not exist: " + lineReq.getProductId()));
            if (!Boolean.TRUE.equals(product.getActive())) {
                throw new ConflictException("Cannot add inactive product to purchase order: " + product.getReference());
            }

            final BigDecimal unitPrice = resolveUnitPrice(vendor.getId(), product.getId(), lineReq.getUnitPrice());
            final BigDecimal lineTotal = unitPrice
                    .multiply(BigDecimal.valueOf(lineReq.getQuantity()))
                    .setScale(2, RoundingMode.HALF_UP);

            final PurchaseOrderLine line = PurchaseOrderLine.builder()
                    .product(product)
                    .quantity(lineReq.getQuantity())
                    .unitPrice(unitPrice)
                    .lineTotal(lineTotal)
                    .receivedQuantity(0)
                    .build();
            po.addLine(line);
            subtotal = subtotal.add(lineTotal);
        }

        po.setSubtotal(subtotal.setScale(2, RoundingMode.HALF_UP));
        po.setTotal(subtotal.setScale(2, RoundingMode.HALF_UP));

        final PurchaseOrder saved = purchaseOrderRepository.save(po);
        log.info("AUDIT PO_CREATED reference={} source={} vendorId={} total={}",
                saved.getReference(), saved.getSource(), vendor.getId(), saved.getTotal());
        return purchaseOrderMapper.toResponse(saved);
    }

    @Override
    @Transactional
    public PurchaseOrderActionResponse submitForApproval(final String id) {
        final PurchaseOrder po = findPoForUpdate(id);
        if (po.getStatus() != PurchaseOrderStatus.DRAFT) {
            throw new IllegalStateException("Only DRAFT purchase orders can be submitted for approval");
        }
        final AgentRunContext ctx = agentRunService.startRunContext(AgentType.PURCHASE_ORDER, "PO_SUBMIT_FOR_APPROVAL");
        try {
            final JsonNode payload = objectMapper.valueToTree(Map.of(
                    "purchaseOrderId", po.getId(),
                    "reference", po.getReference(),
                    "vendorId", po.getVendor().getId(),
                    "total", po.getTotal(),
                    "currency", po.getCurrency()
            ));
            agentRunService.logStep(
                    ctx,
                    "SUBMIT_PO_FOR_APPROVAL",
                    payload,
                    Map.of("status", PurchaseOrderStatus.PENDING_APPROVAL.name()),
                    "SUCCESS",
                    null,
                    null
            );

            final int approvalStep = ctx.currentStep() + 1;
            final ApprovalRequest approval = approvalService.createApproval(
                    AgentType.PURCHASE_ORDER,
                    ctx.getRunId(),
                    approvalStep,
                    payload,
                    po.getReasoning(),
                    "PURCHASE_ORDER",
                    po.getId()
            );

            agentRunService.logStep(
                    ctx,
                    "CREATE_APPROVAL_REQUEST",
                    payload,
                    Map.of("approvalId", approval.getId()),
                    "SUCCESS",
                    null,
                    approval.getId()
            );
            agentRunService.markWaitingApproval(ctx.getRunId(), "Waiting approval for PO " + po.getReference());

            po.setStatus(PurchaseOrderStatus.PENDING_APPROVAL);
            po.setApprovalId(approval.getId());
            po.setRejectionReason(null);
            final PurchaseOrder saved = purchaseOrderRepository.save(po);

            log.info("AUDIT PO_SUBMITTED_FOR_APPROVAL reference={} source={} approvalId={} actor={}",
                    saved.getReference(), saved.getSource(), saved.getApprovalId(), currentActor());

            return PurchaseOrderActionResponse.builder()
                    .purchaseOrderId(saved.getId())
                    .reference(saved.getReference())
                    .status(saved.getStatus())
                    .approvalId(saved.getApprovalId())
                    .message("Purchase order submitted for approval")
                    .build();
        } catch (final RuntimeException ex) {
            agentRunService.logStep(ctx, "SUBMIT_PO_FAILED", Map.of("purchaseOrderId", po.getId()),
                    null, "FAILED", ex.getMessage(), null);
            agentRunService.failRun(ctx.getRunId(), ex.getMessage());
            throw ex;
        }
    }

    @Override
    @Transactional
    public PurchaseOrderResponse approve(final String id, final String approvalId) {
        final PurchaseOrder po = findPoForUpdate(id);
        if (po.getStatus() != PurchaseOrderStatus.DRAFT && po.getStatus() != PurchaseOrderStatus.PENDING_APPROVAL) {
            throw new IllegalStateException("Purchase order cannot be approved from status " + po.getStatus());
        }

        final String effectiveApprovalId = (approvalId != null && !approvalId.isBlank())
                ? approvalId
                : po.getApprovalId();

        if (po.getSource() == PurchaseOrderSource.AGENT) {
            if (effectiveApprovalId == null || effectiveApprovalId.isBlank()) {
                throw new IllegalStateException(
                        "Agent-created purchase orders cannot be approved without a valid ApprovalRequest");
            }
            final ApprovalRequest approval = approvalRequestRepository.findByIdAndDeletedFalse(effectiveApprovalId)
                    .orElseThrow(() -> new IllegalStateException(
                            "ApprovalRequest not found for agent purchase order: " + effectiveApprovalId));
            if (approval.getStatus() != ApprovalStatus.APPROVED) {
                throw new IllegalStateException(
                        "Agent-created purchase order requires APPROVED ApprovalRequest, but status is "
                                + approval.getStatus());
            }
        }

        final String actor = currentActor();
        po.setStatus(PurchaseOrderStatus.APPROVED);
        po.setApprovalId(effectiveApprovalId);
        po.setApprovedBy(actor);
        po.setApprovedAt(LocalDateTime.now());
        po.setRejectionReason(null);

        final PurchaseOrder saved = purchaseOrderRepository.save(po);
        log.info("AUDIT PO_APPROVED reference={} source={} approvalType={} approvalId={} actor={}",
                saved.getReference(),
                saved.getSource(),
                saved.getSource() == PurchaseOrderSource.MANUAL ? "MANUAL_MANAGER" : "APPROVAL_REQUEST",
                effectiveApprovalId,
                actor);
        return purchaseOrderMapper.toResponse(saved);
    }

    @Override
    @Transactional
    public PurchaseOrderResponse rejectApproval(final String id, final String reason) {
        if (reason == null || reason.isBlank()) {
            throw new InvalidRequestException("Rejection reason is required");
        }
        final PurchaseOrder po = findPoForUpdate(id);
        if (po.getStatus() != PurchaseOrderStatus.PENDING_APPROVAL && po.getStatus() != PurchaseOrderStatus.DRAFT) {
            throw new IllegalStateException("Purchase order cannot be rejected from status " + po.getStatus());
        }

        po.setStatus(PurchaseOrderStatus.DRAFT);
        po.setRejectionReason(reason);
        po.setApprovalId(null);
        po.setApprovedBy(null);
        po.setApprovedAt(null);

        final PurchaseOrder saved = purchaseOrderRepository.save(po);
        log.info("AUDIT PO_APPROVAL_REJECTED reference={} reason={} actor={}",
                saved.getReference(), reason, currentActor());
        return purchaseOrderMapper.toResponse(saved);
    }

    @Override
    @Transactional
    public PurchaseOrderActionResponse startNegotiation(
            final String id, final NegotiatePurchaseOrderRequest request) {
        if (request.getTargetUnitPrice().compareTo(request.getWalkAwayUnitPrice()) > 0) {
            throw new InvalidRequestException("Target unit price must be less than or equal to walk-away unit price");
        }
        final PurchaseOrder po = findPoForUpdate(id);
        if (po.getStatus() != PurchaseOrderStatus.DRAFT) {
            throw new IllegalStateException("Only DRAFT purchase orders can start negotiation");
        }

        po.setStatus(PurchaseOrderStatus.NEGOTIATING);
        final PurchaseOrder saved = purchaseOrderRepository.save(po);

        log.info("AUDIT PO_NEGOTIATION_STARTED reference={} target={} walkAway={} maxRounds={} actor={}",
                saved.getReference(), request.getTargetUnitPrice(),
                request.getWalkAwayUnitPrice(), request.getMaxRounds(), currentActor());

        return PurchaseOrderActionResponse.builder()
                .purchaseOrderId(saved.getId())
                .reference(saved.getReference())
                .status(saved.getStatus())
                .negotiationId(saved.getNegotiationId())
                .message("Negotiation started (NegotiationService integration pending P7-T1)")
                .build();
    }

    @Override
    @Transactional
    public PurchaseOrderResponse finalize(final String id) {
        final PurchaseOrder initial = findPoOrThrow(id);
        final List<String> productIds = initial.getLines().stream()
                .filter(line -> !Boolean.TRUE.equals(line.getDeleted()))
                .map(line -> line.getProduct().getId()).distinct().sorted().toList();
        if (productIds.isEmpty()) {
            throw new IllegalStateException("Purchase order has no eligible lines to finalize");
        }
        for (final String productId : productIds) {
            productRepository.findByIdAndDeletedFalseForUpdate(productId)
                    .orElseThrow(() -> new IllegalStateException("Purchase order products changed or are no longer available"));
        }
        final Vendor lockedVendor = vendorRepository.findByIdAndDeletedFalseForUpdate(initial.getVendor().getId())
                .orElseThrow(() -> new EntityNotFoundException("Vendor does not exist"));
        final PurchaseOrder po = findPoForUpdate(id);
        if (!po.getVendor().getId().equals(lockedVendor.getId())) {
            throw new IllegalStateException("Purchase order vendor changed while acquiring source locks");
        }
        final List<String> lineIds = purchaseOrderLineRepository.findSourceLineIds(id).stream().sorted().toList();
        for (final String lineId : lineIds) {
            purchaseOrderLineRepository.lockSourceLine(lineId)
                    .orElseThrow(() -> new IllegalStateException("Purchase order lines changed while acquiring source locks"));
        }
        if (!lineIds.equals(purchaseOrderLineRepository.findSourceLineIds(id).stream().sorted().toList())) {
            throw new IllegalStateException("Purchase order lines changed while acquiring source locks");
        }
        final List<String> currentProductIds = purchaseOrderLineRepository
                .findProductIdsByPurchaseOrderIdAndDeletedFalse(id).stream().distinct().sorted().toList();
        if (!currentProductIds.equals(productIds)) {
            throw new IllegalStateException("Purchase order lines changed while acquiring source locks");
        }
        if (po.getStatus() != PurchaseOrderStatus.APPROVED && po.getStatus() != PurchaseOrderStatus.NEGOTIATING) {
            throw new IllegalStateException("Purchase order cannot be finalized from status " + po.getStatus());
        }
        if (po.getStatus() == PurchaseOrderStatus.NEGOTIATING
                && po.getApprovedAt() == null
                && (po.getApprovalId() == null || po.getApprovalId().isBlank())) {
            throw new IllegalStateException("Negotiating purchase order must be approved before finalizing");
        }
        if (po.getSource() == PurchaseOrderSource.AGENT
                && (po.getApprovalId() == null || po.getApprovalId().isBlank())) {
            throw new IllegalStateException(
                    "Agent-created purchase orders cannot be finalized without a valid ApprovalRequest");
        }

        po.setStatus(PurchaseOrderStatus.FINALIZED);
        po.setFinalizedAt(LocalDateTime.now());
        final PurchaseOrder saved = purchaseOrderRepository.save(po);
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Purchase order knowledge events must be published inside a transaction");
        }
        eventPublisher.publishEvent(new KnowledgePurchaseOrderFinalizedEvent(TenantContext.requireTenant(), saved.getId()));

        log.info("AUDIT PO_FINALIZED reference={} source={} actor={}",
                saved.getReference(), saved.getSource(), currentActor());
        return purchaseOrderMapper.toResponse(saved);
    }

    @Override
    @Transactional
    public PurchaseOrderResponse cancel(final String id, final String reason) {
        if (reason == null || reason.isBlank()) {
            throw new InvalidRequestException("Cancellation reason is required");
        }
        final PurchaseOrder po = findPoForUpdate(id);
        if (po.getStatus() == PurchaseOrderStatus.FINALIZED || po.getStatus() == PurchaseOrderStatus.CANCELLED) {
            throw new IllegalStateException("Purchase order cannot be cancelled from status " + po.getStatus());
        }

        po.setStatus(PurchaseOrderStatus.CANCELLED);
        po.setCancellationReason(reason);
        final PurchaseOrder saved = purchaseOrderRepository.save(po);

        log.info("AUDIT PO_CANCELLED reference={} reason={} actor={}",
                saved.getReference(), reason, currentActor());
        return purchaseOrderMapper.toResponse(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public PurchaseOrderPriceHistoryResponse getPriceHistory(final String id) {
        final PurchaseOrder po = findPoOrThrow(id);
        final String vendorId = po.getVendor().getId();

        final List<PurchaseOrderPriceHistoryResponse.LinePriceHistory> lineHistories = po.getLines().stream()
                .map(line -> {
                    final String productId = line.getProduct().getId();
                    final BigDecimal catalogPrice = vendorProductRepository
                            .findByVendorIdAndProductIdAndDeletedFalse(vendorId, productId)
                            .map(VendorProduct::getUnitPrice)
                            .orElse(null);

                    final List<VendorPriceHistoryResponse.PoPriceEntry> historical = purchaseOrderLineRepository
                            .findPriceHistory(vendorId, productId, HISTORICAL_PRICE_STATUSES)
                            .stream()
                            .filter(hist -> !hist.getPurchaseOrder().getId().equals(po.getId()))
                            .map(hist -> VendorPriceHistoryResponse.PoPriceEntry.builder()
                                    .paidPrice(hist.getUnitPrice())
                                    .currency(hist.getPurchaseOrder().getCurrency())
                                    .poDate(hist.getPurchaseOrder().getCreatedAt() != null
                                            ? hist.getPurchaseOrder().getCreatedAt().toLocalDate()
                                            : null)
                                    .poReference(hist.getPurchaseOrder().getReference())
                                    .build())
                            .toList();

                    return PurchaseOrderPriceHistoryResponse.LinePriceHistory.builder()
                            .productId(productId)
                            .productName(line.getProduct().getName())
                            .productReference(line.getProduct().getReference())
                            .orderedUnitPrice(line.getUnitPrice())
                            .catalogListPrice(catalogPrice)
                            .historicalPoPrices(historical)
                            .build();
                })
                .toList();

        return PurchaseOrderPriceHistoryResponse.builder()
                .purchaseOrderId(po.getId())
                .reference(po.getReference())
                .vendorId(vendorId)
                .vendorName(po.getVendor().getName())
                .currency(po.getCurrency())
                .lines(lineHistories)
                .build();
    }

    private BigDecimal resolveUnitPrice(final String vendorId, final String productId, final BigDecimal requestedPrice) {
        if (requestedPrice != null) {
            return requestedPrice.setScale(4, RoundingMode.HALF_UP);
        }
        final VendorProduct vp = vendorProductRepository.findByVendorIdAndProductIdAndDeletedFalse(vendorId, productId)
                .orElseThrow(() -> new InvalidRequestException(
                        "Unit price is required when product is not in the vendor catalog"));
        if (!Boolean.TRUE.equals(vp.getActive())) {
            throw new InvalidRequestException("Vendor catalog entry is inactive for product " + productId);
        }
        return vp.getUnitPrice().setScale(4, RoundingMode.HALF_UP);
    }

    private PurchaseOrder findPoOrThrow(final String id) {
        return purchaseOrderRepository.findByIdAndDeletedFalse(id)
                .orElseThrow(() -> new EntityNotFoundException("Purchase order does not exist"));
    }

    private PurchaseOrder findPoForUpdate(final String id) {
        return purchaseOrderRepository.findByIdAndDeletedFalseForUpdate(id)
                .orElseThrow(() -> new EntityNotFoundException("Purchase order does not exist"));
    }

    private String currentActor() {
        final Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated() && auth.getName() != null) {
            return auth.getName();
        }
        return "SYSTEM";
    }
}
