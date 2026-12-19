package ali.ragab.saas_multi_tennant_app.controllers;

import ali.ragab.saas_multi_tennant_app.agents.rag.KnowledgeDocumentStatus;
import ali.ragab.saas_multi_tennant_app.agents.rag.KnowledgeSourceType;
import ali.ragab.saas_multi_tennant_app.common.PageResponse;
import ali.ragab.saas_multi_tennant_app.config.TenantSchemaResolver;
import ali.ragab.saas_multi_tennant_app.exceptions.GlobalExceptionHandler;
import ali.ragab.saas_multi_tennant_app.responses.KnowledgeDocumentResponse;
import ali.ragab.saas_multi_tennant_app.responses.KnowledgeReindexResponse;
import ali.ragab.saas_multi_tennant_app.security.ApiAuthenticationEntryPoint;
import ali.ragab.saas_multi_tennant_app.security.JwtAuthenticationFilter;
import ali.ragab.saas_multi_tennant_app.security.JwtTokenService;
import ali.ragab.saas_multi_tennant_app.security.SecurityConfig;
import ali.ragab.saas_multi_tennant_app.services.KnowledgeDocumentService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = KnowledgeController.class)
@ContextConfiguration(classes = {
        KnowledgeController.class,
        GlobalExceptionHandler.class,
        SecurityConfig.class,
        JwtAuthenticationFilter.class,
        ApiAuthenticationEntryPoint.class,
        KnowledgeAuthorizationTest.FilterRegistrationConfig.class
})
class KnowledgeAuthorizationTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private KnowledgeDocumentService knowledgeDocumentService;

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

    private MockMultipartFile sampleFile() {
        return new MockMultipartFile("file", "msa.txt", "text/plain", "Terms".getBytes(StandardCharsets.UTF_8));
    }

    @Test
    @DisplayName("Unauthenticated requests return 401 on all knowledge endpoints")
    void unauthenticatedReturns401() throws Exception {
        mockMvc.perform(multipart("/api/v1/knowledge/documents").file(sampleFile()).param("sourceType", "CONTRACT"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/knowledge/documents")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/knowledge/documents/d-1")).andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/v1/knowledge/documents/d-1")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/knowledge/documents/d-1/reingest")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/knowledge/reindex").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(knowledgeDocumentService);
    }

    @Test
    @DisplayName("Staff roles (USER, SALES_OPERATOR) receive 403 on all knowledge endpoints")
    void staffRolesReturn403() throws Exception {
        for (final String role : List.of("ROLE_USER", "ROLE_SALES_OPERATOR")) {
            final String token = "token-" + role;
            stubToken(token, role);

            mockMvc.perform(multipart("/api/v1/knowledge/documents").file(sampleFile()).param("sourceType", "CONTRACT")
                            .header("Authorization", "Bearer " + token))
                    .andExpect(status().isForbidden());
            mockMvc.perform(get("/api/v1/knowledge/documents").header("Authorization", "Bearer " + token))
                    .andExpect(status().isForbidden());
            mockMvc.perform(get("/api/v1/knowledge/documents/d-1").header("Authorization", "Bearer " + token))
                    .andExpect(status().isForbidden());
            mockMvc.perform(delete("/api/v1/knowledge/documents/d-1").header("Authorization", "Bearer " + token))
                    .andExpect(status().isForbidden());
            mockMvc.perform(post("/api/v1/knowledge/documents/d-1/reingest").header("Authorization", "Bearer " + token))
                    .andExpect(status().isForbidden());
            mockMvc.perform(post("/api/v1/knowledge/reindex").header("Authorization", "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isForbidden());
        }
        verifyNoInteractions(knowledgeDocumentService);
    }

    @Test
    @DisplayName("Manager roles (COMPANY_ADMIN, ADMINISTRATOR) can access all knowledge endpoints")
    void managerRolesAllowed() throws Exception {
        final KnowledgeDocumentResponse doc = KnowledgeDocumentResponse.builder()
                .id("d-1").sourceType(KnowledgeSourceType.CONTRACT).status(KnowledgeDocumentStatus.READY).chunkCount(1L).build();
        when(knowledgeDocumentService.upload(any())).thenReturn(doc);
        when(knowledgeDocumentService.findAll(any(), any(), any(), anyInt(), anyInt()))
                .thenReturn(PageResponse.<KnowledgeDocumentResponse>builder()
                        .content(List.of(doc)).page(0).size(10).totalElements(1).totalPages(1).build());
        when(knowledgeDocumentService.findById("d-1")).thenReturn(doc);
        when(knowledgeDocumentService.reingest("d-1")).thenReturn(doc);
        when(knowledgeDocumentService.reindex(any())).thenReturn(KnowledgeReindexResponse.builder().build());

        for (final String role : List.of("ROLE_COMPANY_ADMIN", "ROLE_ADMINISTRATOR")) {
            final String token = "token-" + role;
            stubToken(token, role);

            mockMvc.perform(multipart("/api/v1/knowledge/documents").file(sampleFile()).param("sourceType", "CONTRACT")
                            .header("Authorization", "Bearer " + token))
                    .andExpect(status().isCreated());
            mockMvc.perform(get("/api/v1/knowledge/documents").header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk());
            mockMvc.perform(get("/api/v1/knowledge/documents/d-1").header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk());
            mockMvc.perform(delete("/api/v1/knowledge/documents/d-1").header("Authorization", "Bearer " + token))
                    .andExpect(status().isNoContent());
            mockMvc.perform(post("/api/v1/knowledge/documents/d-1/reingest").header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/knowledge/reindex").header("Authorization", "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON).content("{}"))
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
