package ali.ragab.saas_multi_tennant_app.controllers;

import ali.ragab.saas_multi_tennant_app.common.PageResponse;
import ali.ragab.saas_multi_tennant_app.config.TenantSchemaResolver;
import ali.ragab.saas_multi_tennant_app.exceptions.GlobalExceptionHandler;
import ali.ragab.saas_multi_tennant_app.responses.VendorNegotiationProfileResponse;
import ali.ragab.saas_multi_tennant_app.responses.VendorPriceHistoryResponse;
import ali.ragab.saas_multi_tennant_app.responses.VendorProductResponse;
import ali.ragab.saas_multi_tennant_app.responses.VendorResponse;
import ali.ragab.saas_multi_tennant_app.security.ApiAuthenticationEntryPoint;
import ali.ragab.saas_multi_tennant_app.security.JwtAuthenticationFilter;
import ali.ragab.saas_multi_tennant_app.security.JwtTokenService;
import ali.ragab.saas_multi_tennant_app.security.SecurityConfig;
import ali.ragab.saas_multi_tennant_app.services.VendorService;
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

import java.math.BigDecimal;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = VendorController.class)
@ContextConfiguration(classes = {
        VendorController.class,
        GlobalExceptionHandler.class,
        SecurityConfig.class,
        JwtAuthenticationFilter.class,
        ApiAuthenticationEntryPoint.class,
        VendorAuthorizationTest.FilterRegistrationConfig.class
})
class VendorAuthorizationTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private VendorService vendorService;

    @MockitoBean
    private JwtTokenService jwtTokenService;

    @MockitoBean
    private TenantSchemaResolver tenantSchemaResolver;

    private static final String VENDOR_JSON = "{\"name\":\"Acme\",\"code\":\"VEND-1\"}";
    private static final String VENDOR_PRODUCT_JSON = "{\"productId\":\"p-1\",\"unitPrice\":10.00}";
    private static final String PROFILE_JSON = "{\"floorPriceRatio\":0.85,\"concessionRate\":0.05,\"maxRoundsDefault\":4}";

    private void stubToken(final String token, final String role) {
        when(jwtTokenService.validateToken(token)).thenReturn(true);
        when(jwtTokenService.getUserIdFromToken(token)).thenReturn("user-1");
        when(jwtTokenService.getTenantIdFromToken(token)).thenReturn("acme");
        when(jwtTokenService.getRoleFromToken(token)).thenReturn(role);
        when(tenantSchemaResolver.resolveTenantSchema("acme")).thenReturn("tenant_acme");
    }

    @Test
    @DisplayName("Unauthenticated requests return 401 on all vendor endpoints")
    void unauthenticatedReturns401() throws Exception {
        mockMvc.perform(get("/api/v1/vendors")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/vendors/v-1")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/vendors").contentType(MediaType.APPLICATION_JSON).content(VENDOR_JSON))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(put("/api/v1/vendors/v-1").contentType(MediaType.APPLICATION_JSON).content(VENDOR_JSON))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/v1/vendors/v-1")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/vendors/v-1/products")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/vendors/v-1/products").contentType(MediaType.APPLICATION_JSON).content(VENDOR_PRODUCT_JSON))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(put("/api/v1/vendors/v-1/products/p-1").contentType(MediaType.APPLICATION_JSON).content(VENDOR_PRODUCT_JSON))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/vendors/v-1/products/p-1/price-history")).andExpect(status().isUnauthorized());
        mockMvc.perform(put("/api/v1/vendors/v-1/negotiation-profile").contentType(MediaType.APPLICATION_JSON).content(PROFILE_JSON))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(vendorService);
    }

    @Test
    @DisplayName("Manager roles (COMPANY_ADMIN, ADMINISTRATOR) can access all 10 vendor endpoints")
    void managersCanAccessAllEndpoints() throws Exception {
        when(vendorService.findAll(anyInt(), anyInt(), any())).thenReturn(PageResponse.<VendorResponse>builder().content(List.of()).build());
        when(vendorService.findById("v-1")).thenReturn(VendorResponse.builder().id("v-1").build());
        when(vendorService.create(any())).thenReturn(VendorResponse.builder().id("v-1").build());
        when(vendorService.update(eq("v-1"), any())).thenReturn(VendorResponse.builder().id("v-1").build());
        when(vendorService.findVendorProducts("v-1")).thenReturn(List.of());
        when(vendorService.addVendorProduct(eq("v-1"), any())).thenReturn(VendorProductResponse.builder().id("vp-1").build());
        when(vendorService.updateVendorProduct(eq("v-1"), eq("p-1"), any())).thenReturn(VendorProductResponse.builder().id("vp-1").build());
        when(vendorService.getPriceHistory("v-1", "p-1")).thenReturn(VendorPriceHistoryResponse.builder().listPrice(BigDecimal.TEN).build());
        when(vendorService.upsertNegotiationProfile(eq("v-1"), any())).thenReturn(VendorNegotiationProfileResponse.builder().vendorId("v-1").build());

        for (String role : List.of("ROLE_COMPANY_ADMIN", "ROLE_ADMINISTRATOR")) {
            String tok = "tok-" + role;
            stubToken(tok, role);

            mockMvc.perform(get("/api/v1/vendors").header("Authorization", "Bearer " + tok))
                    .andExpect(status().isOk());
            mockMvc.perform(get("/api/v1/vendors/v-1").header("Authorization", "Bearer " + tok))
                    .andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/vendors").header("Authorization", "Bearer " + tok)
                    .contentType(MediaType.APPLICATION_JSON).content(VENDOR_JSON))
                    .andExpect(status().isCreated());
            mockMvc.perform(put("/api/v1/vendors/v-1").header("Authorization", "Bearer " + tok)
                    .contentType(MediaType.APPLICATION_JSON).content(VENDOR_JSON))
                    .andExpect(status().isOk());
            mockMvc.perform(delete("/api/v1/vendors/v-1").header("Authorization", "Bearer " + tok))
                    .andExpect(status().isNoContent());
            mockMvc.perform(get("/api/v1/vendors/v-1/products").header("Authorization", "Bearer " + tok))
                    .andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/vendors/v-1/products").header("Authorization", "Bearer " + tok)
                    .contentType(MediaType.APPLICATION_JSON).content(VENDOR_PRODUCT_JSON))
                    .andExpect(status().isCreated());
            mockMvc.perform(put("/api/v1/vendors/v-1/products/p-1").header("Authorization", "Bearer " + tok)
                    .contentType(MediaType.APPLICATION_JSON).content(VENDOR_PRODUCT_JSON))
                    .andExpect(status().isOk());
            mockMvc.perform(get("/api/v1/vendors/v-1/products/p-1/price-history").header("Authorization", "Bearer " + tok))
                    .andExpect(status().isOk());
            mockMvc.perform(put("/api/v1/vendors/v-1/negotiation-profile").header("Authorization", "Bearer " + tok)
                    .contentType(MediaType.APPLICATION_JSON).content(PROFILE_JSON))
                    .andExpect(status().isOk());
        }
    }

    @Test
    @DisplayName("Staff roles (SALES_OPERATOR, USER) can read vendors and catalog, but get 403 on writes, price-history, and negotiation-profile")
    void staffCanReadButForbiddenOnManagerEndpoints() throws Exception {
        when(vendorService.findAll(anyInt(), anyInt(), any())).thenReturn(PageResponse.<VendorResponse>builder().content(List.of()).build());
        when(vendorService.findById("v-1")).thenReturn(VendorResponse.builder().id("v-1").build());
        when(vendorService.findVendorProducts("v-1")).thenReturn(List.of());

        for (String role : List.of("ROLE_SALES_OPERATOR", "ROLE_USER")) {
            String tok = "tok-" + role;
            stubToken(tok, role);

            // Permitted reads
            mockMvc.perform(get("/api/v1/vendors").header("Authorization", "Bearer " + tok))
                    .andExpect(status().isOk());
            mockMvc.perform(get("/api/v1/vendors/v-1").header("Authorization", "Bearer " + tok))
                    .andExpect(status().isOk());
            mockMvc.perform(get("/api/v1/vendors/v-1/products").header("Authorization", "Bearer " + tok))
                    .andExpect(status().isOk());

            // Forbidden manager-only operations
            mockMvc.perform(post("/api/v1/vendors").header("Authorization", "Bearer " + tok)
                    .contentType(MediaType.APPLICATION_JSON).content(VENDOR_JSON))
                    .andExpect(status().isForbidden());
            mockMvc.perform(put("/api/v1/vendors/v-1").header("Authorization", "Bearer " + tok)
                    .contentType(MediaType.APPLICATION_JSON).content(VENDOR_JSON))
                    .andExpect(status().isForbidden());
            mockMvc.perform(delete("/api/v1/vendors/v-1").header("Authorization", "Bearer " + tok))
                    .andExpect(status().isForbidden());
            mockMvc.perform(post("/api/v1/vendors/v-1/products").header("Authorization", "Bearer " + tok)
                    .contentType(MediaType.APPLICATION_JSON).content(VENDOR_PRODUCT_JSON))
                    .andExpect(status().isForbidden());
            mockMvc.perform(put("/api/v1/vendors/v-1/products/p-1").header("Authorization", "Bearer " + tok)
                    .contentType(MediaType.APPLICATION_JSON).content(VENDOR_PRODUCT_JSON))
                    .andExpect(status().isForbidden());
            mockMvc.perform(get("/api/v1/vendors/v-1/products/p-1/price-history").header("Authorization", "Bearer " + tok))
                    .andExpect(status().isForbidden());
            mockMvc.perform(put("/api/v1/vendors/v-1/negotiation-profile").header("Authorization", "Bearer " + tok)
                    .contentType(MediaType.APPLICATION_JSON).content(PROFILE_JSON))
                    .andExpect(status().isForbidden());
        }
    }

    @Test
    @DisplayName("Unspecified endpoint remains denied even when authenticated")
    void unspecifiedEndpointDenied() throws Exception {
        stubToken("tok-admin", "ROLE_COMPANY_ADMIN");

        mockMvc.perform(get("/api/v1/unknown-endpoint").header("Authorization", "Bearer tok-admin"))
                .andExpect(status().isForbidden());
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
