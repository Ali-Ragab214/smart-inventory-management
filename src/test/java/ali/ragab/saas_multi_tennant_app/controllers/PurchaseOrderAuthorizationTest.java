package ali.ragab.saas_multi_tennant_app.controllers;

import ali.ragab.saas_multi_tennant_app.common.PageResponse;
import ali.ragab.saas_multi_tennant_app.config.TenantSchemaResolver;
import ali.ragab.saas_multi_tennant_app.exceptions.GlobalExceptionHandler;
import ali.ragab.saas_multi_tennant_app.responses.PurchaseOrderActionResponse;
import ali.ragab.saas_multi_tennant_app.responses.PurchaseOrderPriceHistoryResponse;
import ali.ragab.saas_multi_tennant_app.responses.PurchaseOrderResponse;
import ali.ragab.saas_multi_tennant_app.security.ApiAuthenticationEntryPoint;
import ali.ragab.saas_multi_tennant_app.security.JwtAuthenticationFilter;
import ali.ragab.saas_multi_tennant_app.security.JwtTokenService;
import ali.ragab.saas_multi_tennant_app.security.SecurityConfig;
import ali.ragab.saas_multi_tennant_app.services.PurchaseOrderService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = PurchaseOrderController.class)
@ContextConfiguration(classes = {
        PurchaseOrderController.class,
        GlobalExceptionHandler.class,
        SecurityConfig.class,
        JwtAuthenticationFilter.class,
        ApiAuthenticationEntryPoint.class,
        PurchaseOrderAuthorizationTest.FilterRegistrationConfig.class
})
class PurchaseOrderAuthorizationTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private PurchaseOrderService purchaseOrderService;

    @MockitoBean
    private JwtTokenService jwtTokenService;

    @MockitoBean
    private TenantSchemaResolver tenantSchemaResolver;

    private static final String CREATE_JSON =
            "{\"vendorId\":\"v-1\",\"lines\":[{\"productId\":\"p-1\",\"quantity\":5,\"unitPrice\":10.00}]}";
    private static final String NEGOTIATE_JSON =
            "{\"targetUnitPrice\":8.00,\"walkAwayUnitPrice\":9.50,\"maxRounds\":3}";
    private static final String CANCEL_JSON =
            "{\"reason\":\"Cancelled by manager\"}";

    private void stubToken(final String token, final String role) {
        when(jwtTokenService.validateToken(token)).thenReturn(true);
        when(jwtTokenService.getUserIdFromToken(token)).thenReturn("user-1");
        when(jwtTokenService.getTenantIdFromToken(token)).thenReturn("acme");
        when(jwtTokenService.getRoleFromToken(token)).thenReturn(role);
        when(tenantSchemaResolver.resolveTenantSchema("acme")).thenReturn("tenant_acme");
    }

    @Test
    @DisplayName("Unauthenticated requests return 401 on all 8 PO endpoints")
    void unauthenticatedReturns401() throws Exception {
        mockMvc.perform(get("/api/v1/purchase-orders")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/purchase-orders/po-1")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/purchase-orders").contentType(MediaType.APPLICATION_JSON).content(CREATE_JSON))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/purchase-orders/po-1/submit-for-approval")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/purchase-orders/po-1/negotiate").contentType(MediaType.APPLICATION_JSON).content(NEGOTIATE_JSON))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/purchase-orders/po-1/finalize")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/purchase-orders/po-1/cancel").contentType(MediaType.APPLICATION_JSON).content(CANCEL_JSON))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/purchase-orders/po-1/price-history")).andExpect(status().isUnauthorized());

        verifyNoInteractions(purchaseOrderService);
    }

    @Test
    @DisplayName("Manager roles (COMPANY_ADMIN, ADMINISTRATOR) can access all 8 PO endpoints")
    void managersCanAccessAllEndpoints() throws Exception {
        when(purchaseOrderService.findAll(any(), any(), anyInt(), anyInt()))
                .thenReturn(PageResponse.<ali.ragab.saas_multi_tennant_app.responses.PurchaseOrderSummaryResponse>builder()
                        .content(List.of()).build());
        when(purchaseOrderService.findById("po-1")).thenReturn(PurchaseOrderResponse.builder().id("po-1").build());
        when(purchaseOrderService.create(any())).thenReturn(PurchaseOrderResponse.builder().id("po-1").build());
        when(purchaseOrderService.submitForApproval("po-1")).thenReturn(PurchaseOrderActionResponse.builder().purchaseOrderId("po-1").build());
        when(purchaseOrderService.startNegotiation(eq("po-1"), any())).thenReturn(PurchaseOrderActionResponse.builder().purchaseOrderId("po-1").build());
        when(purchaseOrderService.finalize("po-1")).thenReturn(PurchaseOrderResponse.builder().id("po-1").build());
        when(purchaseOrderService.cancel(eq("po-1"), any())).thenReturn(PurchaseOrderResponse.builder().id("po-1").build());
        when(purchaseOrderService.getPriceHistory("po-1")).thenReturn(PurchaseOrderPriceHistoryResponse.builder().purchaseOrderId("po-1").build());

        for (final String role : List.of("ROLE_COMPANY_ADMIN", "ROLE_ADMINISTRATOR")) {
            final String tok = "tok-" + role;
            stubToken(tok, role);

            mockMvc.perform(get("/api/v1/purchase-orders").header("Authorization", "Bearer " + tok))
                    .andExpect(status().isOk());
            mockMvc.perform(get("/api/v1/purchase-orders/po-1").header("Authorization", "Bearer " + tok))
                    .andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/purchase-orders").header("Authorization", "Bearer " + tok)
                    .contentType(MediaType.APPLICATION_JSON).content(CREATE_JSON))
                    .andExpect(status().isCreated());
            mockMvc.perform(post("/api/v1/purchase-orders/po-1/submit-for-approval").header("Authorization", "Bearer " + tok))
                    .andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/purchase-orders/po-1/negotiate").header("Authorization", "Bearer " + tok)
                    .contentType(MediaType.APPLICATION_JSON).content(NEGOTIATE_JSON))
                    .andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/purchase-orders/po-1/finalize").header("Authorization", "Bearer " + tok))
                    .andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/purchase-orders/po-1/cancel").header("Authorization", "Bearer " + tok)
                    .contentType(MediaType.APPLICATION_JSON).content(CANCEL_JSON))
                    .andExpect(status().isOk());
            mockMvc.perform(get("/api/v1/purchase-orders/po-1/price-history").header("Authorization", "Bearer " + tok))
                    .andExpect(status().isOk());
        }
    }

    @Test
    @DisplayName("Non-manager roles (SALES_OPERATOR, USER) receive 403 on all 8 PO endpoints")
    void nonManagersReceive403() throws Exception {
        for (final String role : List.of("ROLE_SALES_OPERATOR", "ROLE_USER")) {
            final String tok = "tok-" + role;
            stubToken(tok, role);

            mockMvc.perform(get("/api/v1/purchase-orders").header("Authorization", "Bearer " + tok))
                    .andExpect(status().isForbidden());
            mockMvc.perform(get("/api/v1/purchase-orders/po-1").header("Authorization", "Bearer " + tok))
                    .andExpect(status().isForbidden());
            mockMvc.perform(post("/api/v1/purchase-orders").header("Authorization", "Bearer " + tok)
                    .contentType(MediaType.APPLICATION_JSON).content(CREATE_JSON))
                    .andExpect(status().isForbidden());
            mockMvc.perform(post("/api/v1/purchase-orders/po-1/submit-for-approval").header("Authorization", "Bearer " + tok))
                    .andExpect(status().isForbidden());
            mockMvc.perform(post("/api/v1/purchase-orders/po-1/negotiate").header("Authorization", "Bearer " + tok)
                    .contentType(MediaType.APPLICATION_JSON).content(NEGOTIATE_JSON))
                    .andExpect(status().isForbidden());
            mockMvc.perform(post("/api/v1/purchase-orders/po-1/finalize").header("Authorization", "Bearer " + tok))
                    .andExpect(status().isForbidden());
            mockMvc.perform(post("/api/v1/purchase-orders/po-1/cancel").header("Authorization", "Bearer " + tok)
                    .contentType(MediaType.APPLICATION_JSON).content(CANCEL_JSON))
                    .andExpect(status().isForbidden());
            mockMvc.perform(get("/api/v1/purchase-orders/po-1/price-history").header("Authorization", "Bearer " + tok))
                    .andExpect(status().isForbidden());
        }
        verifyNoInteractions(purchaseOrderService);
    }

    @TestConfiguration
    static class FilterRegistrationConfig {
        @Bean
        FilterRegistrationBean<JwtAuthenticationFilter> disableStandaloneJwtFilter(
                final JwtAuthenticationFilter filter) {
            final FilterRegistrationBean<JwtAuthenticationFilter> reg = new FilterRegistrationBean<>(filter);
            reg.setEnabled(false);
            return reg;
        }
    }
}
