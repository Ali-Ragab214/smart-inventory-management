package ali.ragab.saas_multi_tennant_app.controllers;

import ali.ragab.saas_multi_tennant_app.common.PageResponse;
import ali.ragab.saas_multi_tennant_app.config.TenantSchemaResolver;
import ali.ragab.saas_multi_tennant_app.exceptions.GlobalExceptionHandler;
import ali.ragab.saas_multi_tennant_app.responses.AgentRunResponse;
import ali.ragab.saas_multi_tennant_app.responses.ApprovalResponse;
import ali.ragab.saas_multi_tennant_app.security.ApiAuthenticationEntryPoint;
import ali.ragab.saas_multi_tennant_app.security.JwtAuthenticationFilter;
import ali.ragab.saas_multi_tennant_app.security.JwtTokenService;
import ali.ragab.saas_multi_tennant_app.security.SecurityConfig;
import ali.ragab.saas_multi_tennant_app.services.AgentRunService;
import ali.ragab.saas_multi_tennant_app.services.ApprovalService;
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

@WebMvcTest(controllers = {ApprovalController.class, AgentRunController.class})
@ContextConfiguration(classes = {
        ApprovalController.class,
        AgentRunController.class,
        GlobalExceptionHandler.class,
        SecurityConfig.class,
        JwtAuthenticationFilter.class,
        ApiAuthenticationEntryPoint.class,
        ApprovalAndAgentRunAuthorizationTest.FilterRegistrationConfig.class
})
class ApprovalAndAgentRunAuthorizationTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ApprovalService approvalService;

    @MockitoBean
    private AgentRunService agentRunService;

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
    @DisplayName("Unauthenticated requests return 401 on all approval and agent-run endpoints")
    void unauthenticatedReturns401() throws Exception {
        mockMvc.perform(get("/api/v1/approvals")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/approvals/a-1")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/approvals/a-1/approve").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/approvals/a-1/reject").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"no\"}"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/v1/agent-runs")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/agent-runs/r-1")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/agent-runs/r-1/logs")).andExpect(status().isUnauthorized());

        verifyNoInteractions(approvalService, agentRunService);
    }

    @Test
    @DisplayName("Staff roles (ROLE_USER, ROLE_SALES_OPERATOR) receive 403 on all approval and agent-run endpoints")
    void staffReceives403() throws Exception {
        for (final String staffRole : List.of("ROLE_USER", "ROLE_SALES_OPERATOR")) {
            final String token = "token-" + staffRole;
            stubToken(token, staffRole);

            mockMvc.perform(get("/api/v1/approvals").header("Authorization", "Bearer " + token))
                    .andExpect(status().isForbidden());
            mockMvc.perform(get("/api/v1/approvals/a-1").header("Authorization", "Bearer " + token))
                    .andExpect(status().isForbidden());
            mockMvc.perform(post("/api/v1/approvals/a-1/approve").header("Authorization", "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isForbidden());
            mockMvc.perform(post("/api/v1/approvals/a-1/reject").header("Authorization", "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON).content("{\"note\":\"no\"}"))
                    .andExpect(status().isForbidden());

            mockMvc.perform(get("/api/v1/agent-runs").header("Authorization", "Bearer " + token))
                    .andExpect(status().isForbidden());
            mockMvc.perform(get("/api/v1/agent-runs/r-1").header("Authorization", "Bearer " + token))
                    .andExpect(status().isForbidden());
            mockMvc.perform(get("/api/v1/agent-runs/r-1/logs").header("Authorization", "Bearer " + token))
                    .andExpect(status().isForbidden());
        }

        verifyNoInteractions(approvalService, agentRunService);
    }

    @Test
    @DisplayName("Manager roles (ROLE_COMPANY_ADMIN, ROLE_ADMINISTRATOR) can access all approval and agent-run endpoints")
    void managerAllowed200() throws Exception {
        stubToken("mgr-token", "ROLE_COMPANY_ADMIN");

        when(approvalService.findAll(any(), any(), anyInt(), anyInt()))
                .thenReturn(PageResponse.<ApprovalResponse>builder().content(List.of()).build());
        when(approvalService.findById("a-1")).thenReturn(ApprovalResponse.builder().id("a-1").build());
        when(approvalService.approve(eq("a-1"), any())).thenReturn(ApprovalResponse.builder().id("a-1").build());
        when(approvalService.reject(eq("a-1"), any())).thenReturn(ApprovalResponse.builder().id("a-1").build());

        when(agentRunService.findAll(any(), any(), anyInt(), anyInt()))
                .thenReturn(PageResponse.<AgentRunResponse>builder().content(List.of()).build());
        when(agentRunService.findById("r-1")).thenReturn(AgentRunResponse.builder().id("r-1").build());
        when(agentRunService.findLogs("r-1")).thenReturn(List.of());

        mockMvc.perform(get("/api/v1/approvals").header("Authorization", "Bearer mgr-token"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/approvals/a-1").header("Authorization", "Bearer mgr-token"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/approvals/a-1/approve").header("Authorization", "Bearer mgr-token")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/approvals/a-1/reject").header("Authorization", "Bearer mgr-token")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"note\":\"Rejected\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/agent-runs").header("Authorization", "Bearer mgr-token"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/agent-runs/r-1").header("Authorization", "Bearer mgr-token"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/agent-runs/r-1/logs").header("Authorization", "Bearer mgr-token"))
                .andExpect(status().isOk());
    }

    @TestConfiguration
    static class FilterRegistrationConfig {
        @Bean
        FilterRegistrationBean<JwtAuthenticationFilter> jwtFilterRegistration(final JwtAuthenticationFilter filter) {
            final FilterRegistrationBean<JwtAuthenticationFilter> reg = new FilterRegistrationBean<>(filter);
            reg.setEnabled(false);
            return reg;
        }
    }
}
