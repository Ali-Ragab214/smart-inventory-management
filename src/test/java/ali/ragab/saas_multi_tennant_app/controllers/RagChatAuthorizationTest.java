package ali.ragab.saas_multi_tennant_app.controllers;

import ali.ragab.saas_multi_tennant_app.agents.rag.RagChatService;
import ali.ragab.saas_multi_tennant_app.common.PageResponse;
import ali.ragab.saas_multi_tennant_app.config.TenantSchemaResolver;
import ali.ragab.saas_multi_tennant_app.exceptions.GlobalExceptionHandler;
import ali.ragab.saas_multi_tennant_app.responses.RagChatResponse;
import ali.ragab.saas_multi_tennant_app.responses.RagQueryHistoryResponse;
import ali.ragab.saas_multi_tennant_app.security.ApiAuthenticationEntryPoint;
import ali.ragab.saas_multi_tennant_app.security.JwtAuthenticationFilter;
import ali.ragab.saas_multi_tennant_app.security.JwtTokenService;
import ali.ragab.saas_multi_tennant_app.security.SecurityConfig;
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
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = RagChatController.class)
@ContextConfiguration(classes = {
        RagChatController.class,
        GlobalExceptionHandler.class,
        SecurityConfig.class,
        JwtAuthenticationFilter.class,
        ApiAuthenticationEntryPoint.class,
        RagChatAuthorizationTest.FilterRegistrationConfig.class
})
class RagChatAuthorizationTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private RagChatService ragChatService;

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
    @DisplayName("Unauthenticated requests return 401 on all AI chat endpoints")
    void unauthenticatedReturns401() throws Exception {
        mockMvc.perform(post("/api/v1/ai/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"Hello?\"}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/ai/chat/history")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/ai/chat/rq-1")).andExpect(status().isUnauthorized());
        verifyNoInteractions(ragChatService);
    }

    @Test
    @DisplayName("Staff roles can call POST /api/v1/ai/chat but receive 403 on history endpoints")
    void staffCanChatButCannotReadHistory() throws Exception {
        when(ragChatService.chat(any())).thenReturn(RagChatResponse.builder()
                .queryId("rq-1").answer("ok").grounded(true).sources(List.of()).build());

        for (final String role : List.of("ROLE_USER", "ROLE_SALES_OPERATOR")) {
            final String token = "token-" + role;
            stubToken(token, role);

            mockMvc.perform(post("/api/v1/ai/chat")
                            .header("Authorization", "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"question\":\"What are our payment terms?\"}"))
                    .andExpect(status().isOk());
            mockMvc.perform(get("/api/v1/ai/chat/history")
                            .header("Authorization", "Bearer " + token))
                    .andExpect(status().isForbidden());
            mockMvc.perform(get("/api/v1/ai/chat/rq-1")
                            .header("Authorization", "Bearer " + token))
                    .andExpect(status().isForbidden());
        }
    }

    @Test
    @DisplayName("Manager roles can access chat and history endpoints")
    void managerRolesAllowedEverywhere() throws Exception {
        when(ragChatService.chat(any())).thenReturn(RagChatResponse.builder()
                .queryId("rq-1").answer("ok").grounded(true).sources(List.of()).build());
        when(ragChatService.getHistory(anyInt(), anyInt())).thenReturn(PageResponse.<RagQueryHistoryResponse>builder()
                .content(List.of()).page(0).size(10).totalElements(0).totalPages(0).build());
        when(ragChatService.getById("rq-1")).thenReturn(RagQueryHistoryResponse.builder()
                .queryId("rq-1").question("q").answer("a").sources(List.of()).build());

        for (final String role : List.of("ROLE_COMPANY_ADMIN", "ROLE_ADMINISTRATOR")) {
            final String token = "token-" + role;
            stubToken(token, role);

            mockMvc.perform(post("/api/v1/ai/chat")
                            .header("Authorization", "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"question\":\"What did we last pay Acme for SKU-118?\"}"))
                    .andExpect(status().isOk());
            mockMvc.perform(get("/api/v1/ai/chat/history")
                            .header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk());
            mockMvc.perform(get("/api/v1/ai/chat/rq-1")
                            .header("Authorization", "Bearer " + token))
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
