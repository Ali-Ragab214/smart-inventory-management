package ali.ragab.saas_multi_tennant_app.controllers;

import ali.ragab.saas_multi_tennant_app.common.PageResponse;
import ali.ragab.saas_multi_tennant_app.config.TenantSchemaResolver;
import ali.ragab.saas_multi_tennant_app.exceptions.GlobalExceptionHandler;
import ali.ragab.saas_multi_tennant_app.responses.ForecastResponse;
import ali.ragab.saas_multi_tennant_app.responses.ForecastRunSummaryResponse;
import ali.ragab.saas_multi_tennant_app.security.ApiAuthenticationEntryPoint;
import ali.ragab.saas_multi_tennant_app.security.JwtAuthenticationFilter;
import ali.ragab.saas_multi_tennant_app.security.JwtTokenService;
import ali.ragab.saas_multi_tennant_app.security.SecurityConfig;
import ali.ragab.saas_multi_tennant_app.services.DemandForecastService;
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
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = ForecastController.class)
@ContextConfiguration(classes = {
        ForecastController.class,
        GlobalExceptionHandler.class,
        SecurityConfig.class,
        JwtAuthenticationFilter.class,
        ApiAuthenticationEntryPoint.class,
        ForecastAuthorizationTest.FilterRegistrationConfig.class
})
class ForecastAuthorizationTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private DemandForecastService demandForecastService;

    @MockitoBean
    private JwtTokenService jwtTokenService;

    @MockitoBean
    private TenantSchemaResolver tenantSchemaResolver;

    private void stubToken(final String token, final String role) {
        when(jwtTokenService.validateToken(token)).thenReturn(true);
        when(jwtTokenService.getUserIdFromToken(token)).thenReturn("user-1");
        when(jwtTokenService.getTenantIdFromToken(token)).thenReturn("acme");
        when(jwtTokenService.getRoleFromToken(token)).thenReturn(role);
        when(tenantSchemaResolver.resolveTenantSchema("acme")).thenReturn("tenant_acme");
    }

    @Test
    @DisplayName("Unauthenticated requests return 401 on all forecast endpoints")
    void unauthenticatedReturns401() throws Exception {
        mockMvc.perform(post("/api/v1/forecasts/run").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/forecasts")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/forecasts/products/p-1/latest")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/forecasts/products/p-1/history")).andExpect(status().isUnauthorized());
        verifyNoInteractions(demandForecastService);
    }

    @Test
    @DisplayName("Staff can read list and latest forecasts but receive 403 on run and history")
    void staffPermissions() throws Exception {
        when(demandForecastService.findAll(any(), anyBoolean(), anyInt(), anyInt()))
                .thenReturn(PageResponse.<ForecastResponse>builder().content(List.of()).build());
        when(demandForecastService.findLatestByProductId("p-1"))
                .thenReturn(ForecastResponse.builder().id("fc-1").build());

        for (final String role : List.of("ROLE_USER", "ROLE_SALES_OPERATOR")) {
            final String token = "token-" + role;
            stubToken(token, role);

            mockMvc.perform(post("/api/v1/forecasts/run")
                            .header("Authorization", "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isForbidden());
            mockMvc.perform(get("/api/v1/forecasts").header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk());
            mockMvc.perform(get("/api/v1/forecasts/products/p-1/latest").header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk());
            mockMvc.perform(get("/api/v1/forecasts/products/p-1/history").header("Authorization", "Bearer " + token))
                    .andExpect(status().isForbidden());
        }
    }

    @Test
    @DisplayName("Manager can access all four forecast endpoints")
    void managerPermissions() throws Exception {
        when(demandForecastService.runForecast(any()))
                .thenReturn(ForecastRunSummaryResponse.builder().runId("run-1").forecasts(List.of()).build());
        when(demandForecastService.findAll(any(), anyBoolean(), anyInt(), anyInt()))
                .thenReturn(PageResponse.<ForecastResponse>builder().content(List.of()).build());
        when(demandForecastService.findLatestByProductId("p-1"))
                .thenReturn(ForecastResponse.builder().id("fc-1").build());
        when(demandForecastService.findHistoryByProductId(any(), any())).thenReturn(List.of());

        for (final String role : List.of("ROLE_COMPANY_ADMIN", "ROLE_ADMINISTRATOR")) {
            final String token = "token-" + role;
            stubToken(token, role);

            mockMvc.perform(post("/api/v1/forecasts/run")
                            .header("Authorization", "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isOk());
            mockMvc.perform(get("/api/v1/forecasts").header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk());
            mockMvc.perform(get("/api/v1/forecasts/products/p-1/latest").header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk());
            mockMvc.perform(get("/api/v1/forecasts/products/p-1/history").header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk());
        }
    }

    @TestConfiguration
    static class FilterRegistrationConfig {
        @Bean
        FilterRegistrationBean<JwtAuthenticationFilter> jwtFilterRegistration(final JwtAuthenticationFilter filter) {
            final FilterRegistrationBean<JwtAuthenticationFilter> bean = new FilterRegistrationBean<>(filter);
            bean.setEnabled(false);
            return bean;
        }
    }
}
