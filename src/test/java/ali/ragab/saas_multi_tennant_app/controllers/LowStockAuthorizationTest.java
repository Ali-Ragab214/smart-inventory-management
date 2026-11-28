package ali.ragab.saas_multi_tennant_app.controllers;

import ali.ragab.saas_multi_tennant_app.config.TenantSchemaResolver;
import ali.ragab.saas_multi_tennant_app.exceptions.GlobalExceptionHandler;
import ali.ragab.saas_multi_tennant_app.responses.LowStockItemResponse;
import ali.ragab.saas_multi_tennant_app.security.ApiAuthenticationEntryPoint;
import ali.ragab.saas_multi_tennant_app.security.JwtAuthenticationFilter;
import ali.ragab.saas_multi_tennant_app.security.JwtTokenService;
import ali.ragab.saas_multi_tennant_app.security.SecurityConfig;
import ali.ragab.saas_multi_tennant_app.services.DashboardService;
import ali.ragab.saas_multi_tennant_app.services.StockCountService;
import ali.ragab.saas_multi_tennant_app.services.StockLedgerService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = {DashboardController.class, StockController.class})
@ContextConfiguration(classes = {
        DashboardController.class,
        StockController.class,
        GlobalExceptionHandler.class,
        SecurityConfig.class,
        JwtAuthenticationFilter.class,
        ApiAuthenticationEntryPoint.class,
        LowStockAuthorizationTest.FilterRegistrationConfig.class
})
class LowStockAuthorizationTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private DashboardService dashboardService;

    @MockitoBean
    private StockLedgerService stockLedgerService;

    @MockitoBean
    private StockCountService stockCountService;

    @MockitoBean
    private JwtTokenService jwtTokenService;

    @MockitoBean
    private TenantSchemaResolver tenantSchemaResolver;

    private void stubToken(final String token, final String role) {
        when(this.jwtTokenService.validateToken(token)).thenReturn(true);
        when(this.jwtTokenService.getUserIdFromToken(token)).thenReturn("user-1");
        when(this.jwtTokenService.getTenantIdFromToken(token)).thenReturn("acme");
        when(this.jwtTokenService.getRoleFromToken(token)).thenReturn(role);
        when(this.tenantSchemaResolver.resolveTenantSchema("acme")).thenReturn("tenant_acme");
    }

    @Test
    @DisplayName("Unauthenticated request gets 401 on low-stock endpoints")
    void unauthenticatedGets401() throws Exception {
        this.mockMvc.perform(get("/api/v1/dashboard/low-stock"))
                .andExpect(status().isUnauthorized());
        this.mockMvc.perform(get("/api/v1/stock/low-stock"))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(this.dashboardService);
    }

    @Test
    @DisplayName("COMPANY_ADMIN can access GET /api/v1/dashboard/low-stock")
    void companyAdminCanAccessDashboardLowStock() throws Exception {
        stubToken("tok-company-admin", "ROLE_COMPANY_ADMIN");
        when(this.dashboardService.getLowStockItems(any())).thenReturn(List.of(
                LowStockItemResponse.builder().productId("p1").sku("SKU-1").onHand(0).reorderPoint(5).build()));

        this.mockMvc.perform(get("/api/v1/dashboard/low-stock")
                        .header("Authorization", "Bearer tok-company-admin"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("ADMINISTRATOR can access GET /api/v1/dashboard/low-stock")
    void administratorCanAccessDashboardLowStock() throws Exception {
        stubToken("tok-admin", "ROLE_ADMINISTRATOR");
        when(this.dashboardService.getLowStockItems(any())).thenReturn(List.of());

        this.mockMvc.perform(get("/api/v1/dashboard/low-stock")
                        .header("Authorization", "Bearer tok-admin"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("SALES_OPERATOR gets 403 on GET /api/v1/dashboard/low-stock")
    void salesOperatorForbiddenOnDashboardLowStock() throws Exception {
        stubToken("tok-sales", "ROLE_SALES_OPERATOR");

        this.mockMvc.perform(get("/api/v1/dashboard/low-stock")
                        .header("Authorization", "Bearer tok-sales"))
                .andExpect(status().isForbidden());

        verifyNoInteractions(this.dashboardService);
    }

    @Test
    @DisplayName("USER gets 403 on GET /api/v1/dashboard/low-stock")
    void userForbiddenOnDashboardLowStock() throws Exception {
        stubToken("tok-user", "ROLE_USER");

        this.mockMvc.perform(get("/api/v1/dashboard/low-stock")
                        .header("Authorization", "Bearer tok-user"))
                .andExpect(status().isForbidden());

        verifyNoInteractions(this.dashboardService);
    }

    @Test
    @DisplayName("COMPANY_ADMIN can access GET /api/v1/stock/low-stock")
    void companyAdminCanAccessStockLowStock() throws Exception {
        stubToken("tok-company-admin", "ROLE_COMPANY_ADMIN");
        when(this.dashboardService.getLowStockItems(null)).thenReturn(List.of());

        this.mockMvc.perform(get("/api/v1/stock/low-stock")
                        .header("Authorization", "Bearer tok-company-admin"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("ADMINISTRATOR can access GET /api/v1/stock/low-stock")
    void administratorCanAccessStockLowStock() throws Exception {
        stubToken("tok-admin", "ROLE_ADMINISTRATOR");
        when(this.dashboardService.getLowStockItems(null)).thenReturn(List.of());

        this.mockMvc.perform(get("/api/v1/stock/low-stock")
                        .header("Authorization", "Bearer tok-admin"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("SALES_OPERATOR gets 403 on GET /api/v1/stock/low-stock")
    void salesOperatorForbiddenOnStockLowStock() throws Exception {
        stubToken("tok-sales", "ROLE_SALES_OPERATOR");

        this.mockMvc.perform(get("/api/v1/stock/low-stock")
                        .header("Authorization", "Bearer tok-sales"))
                .andExpect(status().isForbidden());

        verifyNoInteractions(this.dashboardService);
    }

    @Test
    @DisplayName("USER gets 403 on GET /api/v1/stock/low-stock")
    void userForbiddenOnStockLowStock() throws Exception {
        stubToken("tok-user", "ROLE_USER");

        this.mockMvc.perform(get("/api/v1/stock/low-stock")
                        .header("Authorization", "Bearer tok-user"))
                .andExpect(status().isForbidden());

        verifyNoInteractions(this.dashboardService);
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
