package ali.ragab.saas_multi_tennant_app.services.impl;

import ali.ragab.saas_multi_tennant_app.agents.common.AgentRunContext;
import ali.ragab.saas_multi_tennant_app.agents.common.AgentType;
import ali.ragab.saas_multi_tennant_app.agents.common.ApprovalStatus;
import ali.ragab.saas_multi_tennant_app.config.TenantContext;
import ali.ragab.saas_multi_tennant_app.entities.ApprovalRequest;
import ali.ragab.saas_multi_tennant_app.entities.Product;
import ali.ragab.saas_multi_tennant_app.entities.PurchaseOrder;
import ali.ragab.saas_multi_tennant_app.entities.PurchaseOrderLine;
import ali.ragab.saas_multi_tennant_app.entities.PurchaseOrderSource;
import ali.ragab.saas_multi_tennant_app.entities.PurchaseOrderStatus;
import ali.ragab.saas_multi_tennant_app.entities.Vendor;
import ali.ragab.saas_multi_tennant_app.entities.VendorProduct;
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
import ali.ragab.saas_multi_tennant_app.responses.PurchaseOrderResponse;
import ali.ragab.saas_multi_tennant_app.services.AgentRunService;
import ali.ragab.saas_multi_tennant_app.services.ApprovalService;
import ali.ragab.saas_multi_tennant_app.services.PurchaseOrderNumberGenerator;
import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PurchaseOrderServiceImplTest {

    @Mock private PurchaseOrderRepository purchaseOrderRepository;
    @Mock private PurchaseOrderLineRepository purchaseOrderLineRepository;
    @Mock private VendorRepository vendorRepository;
    @Mock private ProductRepository productRepository;
    @Mock private VendorProductRepository vendorProductRepository;
    @Mock private PurchaseOrderNumberGenerator numberGenerator;
    @Mock private AgentRunService agentRunService;
    @Mock private ApprovalService approvalService;
    @Mock private ApprovalRequestRepository approvalRequestRepository;
    @Mock private ApplicationEventPublisher eventPublisher;

    private PurchaseOrderServiceImpl service;

    private Vendor activeVendor;
    private Product activeProduct1;
    private Product activeProduct2;

    @BeforeEach
    void setUp() {
        TenantContext.setCurrentTenant("test-tenant");
        TransactionSynchronizationManager.setActualTransactionActive(true);
        service = new PurchaseOrderServiceImpl(
                purchaseOrderRepository,
                purchaseOrderLineRepository,
                vendorRepository,
                productRepository,
                vendorProductRepository,
                numberGenerator,
                new PurchaseOrderMapper(),
                agentRunService,
                approvalService,
                approvalRequestRepository,
                new ObjectMapper(),
                eventPublisher
        );

        activeVendor = Vendor.builder()
                .id("v-1").name("Acme").code("V-1").currency("USD").active(true).build();
        activeProduct1 = Product.builder()
                .id("p-1").name("Widget").reference("SKU-1").active(true).alertThreshold(5)
                .price(new BigDecimal("10.00")).build();
        activeProduct2 = Product.builder()
                .id("p-2").name("Gadget").reference("SKU-2").active(true).alertThreshold(5)
                .price(new BigDecimal("20.00")).build();
    }

    @AfterEach
    void clearTransactionContext() {
        TransactionSynchronizationManager.setActualTransactionActive(false);
        TenantContext.clearCurrentTenant();
    }

    @Test
    @DisplayName("Create computes BigDecimal unitPrice (scale 4), lineTotal (scale 2), and subtotal/total")
    void createComputesBigDecimalTotals() {
        when(vendorRepository.findByIdAndDeletedFalseForUpdate("v-1")).thenReturn(Optional.of(activeVendor));
        when(productRepository.findByIdAndDeletedFalseForUpdate("p-1")).thenReturn(Optional.of(activeProduct1));
        when(productRepository.findByIdAndDeletedFalseForUpdate("p-2")).thenReturn(Optional.of(activeProduct2));
        when(vendorProductRepository.findByVendorIdAndProductIdAndDeletedFalse("v-1", "p-2"))
                .thenReturn(Optional.of(VendorProduct.builder()
                        .vendor(activeVendor).product(activeProduct2)
                        .unitPrice(new BigDecimal("12.3456")).active(true).build()));
        when(numberGenerator.nextReference()).thenReturn("PO-2026-000001");
        when(purchaseOrderRepository.save(any(PurchaseOrder.class))).thenAnswer(inv -> {
            final PurchaseOrder po = inv.getArgument(0);
            po.setId("po-1");
            return po;
        });

        final PurchaseOrderRequest request = PurchaseOrderRequest.builder()
                .vendorId("v-1")
                .reasoning("Low stock reorder")
                .lines(List.of(
                        PurchaseOrderLineRequest.builder()
                                .productId("p-1").quantity(3).unitPrice(new BigDecimal("10.1255")).build(),
                        PurchaseOrderLineRequest.builder()
                                .productId("p-2").quantity(2).build() // uses catalog price 12.3456
                ))
                .build();

        final PurchaseOrderResponse response = service.create(request);

        assertEquals(PurchaseOrderStatus.DRAFT, response.getStatus());
        assertEquals(PurchaseOrderSource.MANUAL, response.getSource());
        assertEquals("PO-2026-000001", response.getReference());
        // 3 * 10.1255 = 30.3765 -> 30.38; 2 * 12.3456 = 24.6912 -> 24.69; sum = 55.07
        assertEquals(new BigDecimal("30.38"), response.getLines().get(0).getLineTotal());
        assertEquals(new BigDecimal("10.1255"), response.getLines().get(0).getUnitPrice());
        assertEquals(new BigDecimal("24.69"), response.getLines().get(1).getLineTotal());
        assertEquals(new BigDecimal("55.07"), response.getSubtotal());
        assertEquals(new BigDecimal("55.07"), response.getTotal());
    }

    @Test
    @DisplayName("Lifecycle: DRAFT -> PENDING_APPROVAL -> APPROVED -> FINALIZED")
    void lifecycleSubmitApproveFinalize() {
        final PurchaseOrder po = PurchaseOrder.builder()
                .id("po-1").reference("PO-2026-000001").vendor(activeVendor)
                .status(PurchaseOrderStatus.DRAFT).source(PurchaseOrderSource.MANUAL)
                .subtotal(new BigDecimal("100.00")).total(new BigDecimal("100.00"))
                .build();
        po.addLine(PurchaseOrderLine.builder()
                .id("line-1").product(activeProduct1).quantity(1)
                .unitPrice(BigDecimal.TEN).lineTotal(BigDecimal.TEN).build());
        when(purchaseOrderRepository.findByIdAndDeletedFalse("po-1")).thenReturn(Optional.of(po));
        when(purchaseOrderRepository.findByIdAndDeletedFalseForUpdate("po-1")).thenReturn(Optional.of(po));
        when(productRepository.findByIdAndDeletedFalseForUpdate("p-1")).thenReturn(Optional.of(activeProduct1));
        when(vendorRepository.findByIdAndDeletedFalseForUpdate("v-1")).thenReturn(Optional.of(activeVendor));
        when(purchaseOrderLineRepository.findSourceLineIds("po-1")).thenReturn(List.of("line-1"));
        when(purchaseOrderLineRepository.lockSourceLine("line-1")).thenReturn(Optional.of("line-1"));
        when(purchaseOrderLineRepository.findProductIdsByPurchaseOrderIdAndDeletedFalse("po-1"))
                .thenReturn(List.of("p-1"));
        when(purchaseOrderRepository.save(any(PurchaseOrder.class))).thenAnswer(inv -> inv.getArgument(0));
        when(agentRunService.startRunContext(eq(AgentType.PURCHASE_ORDER), anyString()))
                .thenReturn(new AgentRunContext("run-1", AgentType.PURCHASE_ORDER));
        when(approvalService.createApproval(any(), anyString(), anyInt(), any(), any(), anyString(), anyString()))
                .thenReturn(ApprovalRequest.builder().id("appr-1").build());

        final PurchaseOrderActionResponse submitted = service.submitForApproval("po-1");
        assertEquals(PurchaseOrderStatus.PENDING_APPROVAL, submitted.getStatus());

        final PurchaseOrderResponse approved = service.approve("po-1", null);
        assertEquals(PurchaseOrderStatus.APPROVED, approved.getStatus());
        assertNotNull(approved.getApprovedAt());
        assertNotNull(approved.getApprovedBy());

        final PurchaseOrderResponse finalized = service.finalize("po-1");
        assertEquals(PurchaseOrderStatus.FINALIZED, finalized.getStatus());
        assertNotNull(finalized.getFinalizedAt());
    }

    @Test
    @DisplayName("Agent-created PO cannot be approved or finalized without ApprovalRequest id")
    void agentPoRequiresApprovalId() {
        final PurchaseOrder agentPo = PurchaseOrder.builder()
                .id("po-agent").reference("PO-2026-000002").vendor(activeVendor)
                .status(PurchaseOrderStatus.PENDING_APPROVAL).source(PurchaseOrderSource.AGENT)
                .subtotal(new BigDecimal("100.00")).total(new BigDecimal("100.00"))
                .build();
        when(purchaseOrderRepository.findByIdAndDeletedFalseForUpdate("po-agent")).thenReturn(Optional.of(agentPo));

        assertThrows(IllegalStateException.class, () -> service.approve("po-agent", null));
        assertThrows(IllegalStateException.class, () -> service.approve("po-agent", "  "));

        when(purchaseOrderRepository.save(any(PurchaseOrder.class))).thenAnswer(inv -> inv.getArgument(0));
        when(approvalRequestRepository.findByIdAndDeletedFalse("appr-123"))
                .thenReturn(Optional.of(ApprovalRequest.builder().id("appr-123").status(ApprovalStatus.APPROVED).build()));
        final PurchaseOrderResponse approved = service.approve("po-agent", "appr-123");
        assertEquals(PurchaseOrderStatus.APPROVED, approved.getStatus());
        assertEquals("appr-123", approved.getApprovalId());
    }

    @Test
    @DisplayName("Rejecting approval returns PO to DRAFT with rejectionReason recorded")
    void rejectApprovalReturnsToDraftWithReason() {
        final PurchaseOrder po = PurchaseOrder.builder()
                .id("po-1").reference("PO-2026-000001").vendor(activeVendor)
                .status(PurchaseOrderStatus.PENDING_APPROVAL).source(PurchaseOrderSource.AGENT)
                .subtotal(new BigDecimal("100.00")).total(new BigDecimal("100.00"))
                .build();
        when(purchaseOrderRepository.findByIdAndDeletedFalseForUpdate("po-1")).thenReturn(Optional.of(po));
        when(purchaseOrderRepository.save(any(PurchaseOrder.class))).thenAnswer(inv -> inv.getArgument(0));

        final PurchaseOrderResponse rejected = service.rejectApproval("po-1", "Price too high");

        assertEquals(PurchaseOrderStatus.DRAFT, rejected.getStatus());
        assertEquals("Price too high", rejected.getRejectionReason());
        assertNull(rejected.getApprovalId());
    }

    @Test
    @DisplayName("Invalid state transitions throw IllegalStateException")
    void invalidTransitionsThrowIllegalState() {
        final PurchaseOrder draftPo = PurchaseOrder.builder()
                .id("po-draft").reference("PO-2026-000003").vendor(activeVendor)
                .status(PurchaseOrderStatus.DRAFT).source(PurchaseOrderSource.MANUAL)
                .subtotal(BigDecimal.TEN).total(BigDecimal.TEN)
                .build();
        draftPo.addLine(PurchaseOrderLine.builder()
                .id("line-draft").product(activeProduct1).quantity(1)
                .unitPrice(BigDecimal.TEN).lineTotal(BigDecimal.TEN).build());
        when(purchaseOrderRepository.findByIdAndDeletedFalse("po-draft")).thenReturn(Optional.of(draftPo));
        when(productRepository.findByIdAndDeletedFalseForUpdate("p-1")).thenReturn(Optional.of(activeProduct1));
        when(vendorRepository.findByIdAndDeletedFalseForUpdate("v-1")).thenReturn(Optional.of(activeVendor));
        when(purchaseOrderRepository.findByIdAndDeletedFalseForUpdate("po-draft"))
                .thenReturn(Optional.of(draftPo));
        when(purchaseOrderLineRepository.findSourceLineIds("po-draft")).thenReturn(List.of("line-draft"));
        when(purchaseOrderLineRepository.lockSourceLine("line-draft"))
                .thenReturn(Optional.of("line-draft"));
        when(purchaseOrderLineRepository.findProductIdsByPurchaseOrderIdAndDeletedFalse("po-draft"))
                .thenReturn(List.of("p-1"));

        // Cannot finalize directly from DRAFT
        assertThrows(IllegalStateException.class, () -> service.finalize("po-draft"));

        final PurchaseOrder finalizedPo = PurchaseOrder.builder()
                .id("po-fin").reference("PO-2026-000004").vendor(activeVendor)
                .status(PurchaseOrderStatus.FINALIZED).source(PurchaseOrderSource.MANUAL)
                .subtotal(BigDecimal.TEN).total(BigDecimal.TEN)
                .build();
        when(purchaseOrderRepository.findByIdAndDeletedFalseForUpdate("po-fin")).thenReturn(Optional.of(finalizedPo));

        // Cannot cancel or submit or negotiate a FINALIZED PO
        assertThrows(IllegalStateException.class, () -> service.cancel("po-fin", "Too late"));
        assertThrows(IllegalStateException.class, () -> service.submitForApproval("po-fin"));
        assertThrows(IllegalStateException.class, () -> service.startNegotiation("po-fin",
                NegotiatePurchaseOrderRequest.builder()
                        .targetUnitPrice(BigDecimal.ONE).walkAwayUnitPrice(BigDecimal.TEN).maxRounds(3).build()));
    }

    @Test
    @DisplayName("Negotiation rejects targetUnitPrice > walkAwayUnitPrice")
    void negotiationValidatesPriceBounds() {
        final NegotiatePurchaseOrderRequest invalidReq = NegotiatePurchaseOrderRequest.builder()
                .targetUnitPrice(new BigDecimal("20.00"))
                .walkAwayUnitPrice(new BigDecimal("15.00"))
                .maxRounds(3)
                .build();

        assertThrows(InvalidRequestException.class, () -> service.startNegotiation("po-1", invalidReq));
    }
}
