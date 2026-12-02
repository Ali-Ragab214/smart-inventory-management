package ali.ragab.saas_multi_tennant_app.controllers;

import ali.ragab.saas_multi_tennant_app.common.PageResponse;
import ali.ragab.saas_multi_tennant_app.entities.PurchaseOrderSource;
import ali.ragab.saas_multi_tennant_app.entities.PurchaseOrderStatus;
import ali.ragab.saas_multi_tennant_app.exceptions.GlobalExceptionHandler;
import ali.ragab.saas_multi_tennant_app.requests.CancelPurchaseOrderRequest;
import ali.ragab.saas_multi_tennant_app.requests.NegotiatePurchaseOrderRequest;
import ali.ragab.saas_multi_tennant_app.requests.PurchaseOrderLineRequest;
import ali.ragab.saas_multi_tennant_app.requests.PurchaseOrderRequest;
import ali.ragab.saas_multi_tennant_app.responses.PurchaseOrderActionResponse;
import ali.ragab.saas_multi_tennant_app.responses.PurchaseOrderPriceHistoryResponse;
import ali.ragab.saas_multi_tennant_app.responses.PurchaseOrderResponse;
import ali.ragab.saas_multi_tennant_app.responses.PurchaseOrderSummaryResponse;
import ali.ragab.saas_multi_tennant_app.services.PurchaseOrderService;
import jakarta.persistence.EntityNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PurchaseOrderControllerTest {

    private PurchaseOrderService purchaseOrderService;
    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        purchaseOrderService = mock(PurchaseOrderService.class);
        mockMvc = MockMvcBuilders
                .standaloneSetup(new PurchaseOrderController(purchaseOrderService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    @DisplayName("POST /api/v1/purchase-orders returns 201 Created DRAFT")
    void createReturns201() throws Exception {
        final PurchaseOrderRequest request = PurchaseOrderRequest.builder()
                .vendorId("v-1")
                .reasoning("Low stock")
                .lines(List.of(PurchaseOrderLineRequest.builder()
                        .productId("p-1").quantity(10).unitPrice(new BigDecimal("5.5000")).build()))
                .build();
        when(purchaseOrderService.create(any())).thenReturn(PurchaseOrderResponse.builder()
                .id("po-1")
                .reference("PO-2026-000001")
                .vendorId("v-1")
                .status(PurchaseOrderStatus.DRAFT)
                .source(PurchaseOrderSource.MANUAL)
                .total(new BigDecimal("55.00"))
                .build());

        mockMvc.perform(post("/api/v1/purchase-orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value("po-1"))
                .andExpect(jsonPath("$.reference").value("PO-2026-000001"))
                .andExpect(jsonPath("$.status").value("DRAFT"));
    }

    @Test
    @DisplayName("POST /api/v1/purchase-orders with empty lines returns 400")
    void createWithEmptyLinesReturns400() throws Exception {
        final PurchaseOrderRequest request = PurchaseOrderRequest.builder()
                .vendorId("v-1")
                .lines(List.of())
                .build();

        mockMvc.perform(post("/api/v1/purchase-orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("GET /api/v1/purchase-orders returns paginated summary")
    void findAllReturns200() throws Exception {
        when(purchaseOrderService.findAll(null, null, 0, 10))
                .thenReturn(PageResponse.<PurchaseOrderSummaryResponse>builder()
                        .content(List.of(PurchaseOrderSummaryResponse.builder()
                                .id("po-1").reference("PO-2026-000001").status(PurchaseOrderStatus.DRAFT).build()))
                        .page(0).size(10).totalElements(1).totalPages(1).build());

        mockMvc.perform(get("/api/v1/purchase-orders"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].reference").value("PO-2026-000001"));
    }

    @Test
    @DisplayName("GET /api/v1/purchase-orders/{id} returns 404 when missing")
    void findByIdMissingReturns404() throws Exception {
        when(purchaseOrderService.findById("missing")).thenThrow(new EntityNotFoundException("Purchase order does not exist"));

        mockMvc.perform(get("/api/v1/purchase-orders/missing"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("POST /api/v1/purchase-orders/{id}/finalize returns 409 on IllegalStateException")
    void finalizeInvalidStateReturns409() throws Exception {
        when(purchaseOrderService.finalize("po-1"))
                .thenThrow(new IllegalStateException("Purchase order cannot be finalized from status DRAFT"));

        mockMvc.perform(post("/api/v1/purchase-orders/po-1/finalize"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));
    }

    @Test
    @DisplayName("POST submit-for-approval, negotiate, cancel, and GET price-history return 200")
    void actionEndpointsReturn200() throws Exception {
        when(purchaseOrderService.submitForApproval("po-1"))
                .thenReturn(PurchaseOrderActionResponse.builder()
                        .purchaseOrderId("po-1").status(PurchaseOrderStatus.PENDING_APPROVAL).build());
        when(purchaseOrderService.startNegotiation(eq("po-1"), any()))
                .thenReturn(PurchaseOrderActionResponse.builder()
                        .purchaseOrderId("po-1").status(PurchaseOrderStatus.NEGOTIATING).build());
        when(purchaseOrderService.cancel("po-1", "No longer needed"))
                .thenReturn(PurchaseOrderResponse.builder()
                        .id("po-1").status(PurchaseOrderStatus.CANCELLED).cancellationReason("No longer needed").build());
        when(purchaseOrderService.getPriceHistory("po-1"))
                .thenReturn(PurchaseOrderPriceHistoryResponse.builder()
                        .purchaseOrderId("po-1").reference("PO-2026-000001").lines(List.of()).build());

        mockMvc.perform(post("/api/v1/purchase-orders/po-1/submit-for-approval"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING_APPROVAL"));

        mockMvc.perform(post("/api/v1/purchase-orders/po-1/negotiate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(NegotiatePurchaseOrderRequest.builder()
                                .targetUnitPrice(BigDecimal.valueOf(8))
                                .walkAwayUnitPrice(BigDecimal.valueOf(10))
                                .maxRounds(3).build())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("NEGOTIATING"));

        mockMvc.perform(post("/api/v1/purchase-orders/po-1/cancel")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(CancelPurchaseOrderRequest.builder()
                                .reason("No longer needed").build())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        mockMvc.perform(get("/api/v1/purchase-orders/po-1/price-history"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.purchaseOrderId").value("po-1"));
    }
}
