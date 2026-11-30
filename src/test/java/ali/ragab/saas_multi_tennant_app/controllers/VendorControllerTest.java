package ali.ragab.saas_multi_tennant_app.controllers;

import ali.ragab.saas_multi_tennant_app.common.PageResponse;
import ali.ragab.saas_multi_tennant_app.exceptions.DuplicateResourceException;
import ali.ragab.saas_multi_tennant_app.exceptions.GlobalExceptionHandler;
import ali.ragab.saas_multi_tennant_app.requests.VendorNegotiationProfileRequest;
import ali.ragab.saas_multi_tennant_app.requests.VendorProductRequest;
import ali.ragab.saas_multi_tennant_app.requests.VendorRequest;
import ali.ragab.saas_multi_tennant_app.responses.VendorNegotiationProfileResponse;
import ali.ragab.saas_multi_tennant_app.responses.VendorPriceHistoryResponse;
import ali.ragab.saas_multi_tennant_app.responses.VendorProductResponse;
import ali.ragab.saas_multi_tennant_app.responses.VendorResponse;
import ali.ragab.saas_multi_tennant_app.services.VendorService;
import jakarta.persistence.EntityNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class VendorControllerTest {

    private VendorService vendorService;
    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        vendorService = mock(VendorService.class);
        mockMvc = MockMvcBuilders
                .standaloneSetup(new VendorController(vendorService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    @DisplayName("POST /api/v1/vendors returns 201 Created")
    void createVendorReturns201() throws Exception {
        VendorRequest req = VendorRequest.builder().name("Acme Supply").code("VEND-1").build();
        when(vendorService.create(any())).thenReturn(VendorResponse.builder()
                .id("v-1").name("Acme Supply").code("VEND-1").currency("USD").active(true).build());

        mockMvc.perform(post("/api/v1/vendors")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value("v-1"))
                .andExpect(jsonPath("$.code").value("VEND-1"));
    }

    @Test
    @DisplayName("POST /api/v1/vendors returns 400 on blank name/code")
    void createVendorValidationFails() throws Exception {
        VendorRequest req = VendorRequest.builder().name("").code("").build();

        mockMvc.perform(post("/api/v1/vendors")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("POST /api/v1/vendors returns 409 on DuplicateResourceException")
    void createVendorDuplicateCodeReturns409() throws Exception {
        VendorRequest req = VendorRequest.builder().name("Acme").code("DUP").build();
        when(vendorService.create(any())).thenThrow(new DuplicateResourceException("Vendor already exists"));

        mockMvc.perform(post("/api/v1/vendors")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("GET /api/v1/vendors returns paginated list")
    void listVendorsReturnsPage() throws Exception {
        PageResponse<VendorResponse> page = PageResponse.<VendorResponse>builder()
                .content(List.of(VendorResponse.builder().id("v-1").name("Acme").code("V1").build()))
                .page(0).size(10).totalElements(1).totalPages(1).isFirst(true).isLast(true).build();
        when(vendorService.findAll(0, 10, true)).thenReturn(page);

        mockMvc.perform(get("/api/v1/vendors").param("active", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value("v-1"));
    }

    @Test
    @DisplayName("GET /api/v1/vendors/{id} returns 404 when missing")
    void getMissingVendorReturns404() throws Exception {
        when(vendorService.findById("missing")).thenThrow(new EntityNotFoundException("Vendor does not exist"));

        mockMvc.perform(get("/api/v1/vendors/missing"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("DELETE /api/v1/vendors/{id} returns 204")
    void deleteVendorReturns204() throws Exception {
        mockMvc.perform(delete("/api/v1/vendors/v-1"))
                .andExpect(status().isNoContent());
    }

    @Test
    @DisplayName("POST /api/v1/vendors/{id}/products rejects invalid price, leadTimeDays, minOrderQty")
    void addVendorProductValidationRejectsInvalidValues() throws Exception {
        VendorProductRequest invalid = VendorProductRequest.builder()
                .productId("p-1")
                .unitPrice(new BigDecimal("-5.00"))
                .leadTimeDays(-1)
                .minOrderQty(0)
                .build();

        mockMvc.perform(post("/api/v1/vendors/v-1/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalid)))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("GET /api/v1/vendors/{id}/products/{pid}/price-history returns listPrice and empty poPrices")
    void priceHistoryReturnsCatalogAndEmptyPoPrices() throws Exception {
        when(vendorService.getPriceHistory("v-1", "p-1")).thenReturn(
                VendorPriceHistoryResponse.builder()
                        .listPrice(new BigDecimal("19.9900"))
                        .currency("USD")
                        .poPrices(List.of())
                        .build());

        mockMvc.perform(get("/api/v1/vendors/v-1/products/p-1/price-history"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.listPrice").value(19.99))
                .andExpect(jsonPath("$.poPrices").isArray())
                .andExpect(jsonPath("$.poPrices.length()").value(0));
    }

    @Test
    @DisplayName("PUT /api/v1/vendors/{id}/negotiation-profile omits floorPriceRatio and concessionRate in JSON")
    void upsertNegotiationProfileDoesNotLeakSensitiveFields() throws Exception {
        VendorNegotiationProfileRequest req = VendorNegotiationProfileRequest.builder()
                .floorPriceRatio(new BigDecimal("0.8500"))
                .concessionRate(new BigDecimal("0.0500"))
                .maxRoundsDefault(5)
                .active(true)
                .build();

        when(vendorService.upsertNegotiationProfile(eq("v-1"), any())).thenReturn(
                VendorNegotiationProfileResponse.builder()
                        .vendorId("v-1")
                        .maxRoundsDefault(5)
                        .active(true)
                        .updatedAt(LocalDateTime.now())
                        .build());

        mockMvc.perform(put("/api/v1/vendors/v-1/negotiation-profile")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.vendorId").value("v-1"))
                .andExpect(jsonPath("$.maxRoundsDefault").value(5))
                .andExpect(jsonPath("$.floorPriceRatio").doesNotExist())
                .andExpect(jsonPath("$.concessionRate").doesNotExist())
                .andExpect(content().string(not(containsString("floorPriceRatio"))))
                .andExpect(content().string(not(containsString("concessionRate"))));
    }

    @Test
    @DisplayName("POST /api/v1/vendors returns 400 when defaultLeadTimeDays is negative")
    void createVendorRejectsNegativeLeadTime() throws Exception {
        VendorRequest req = VendorRequest.builder()
                .name("Acme")
                .code("V-1")
                .defaultLeadTimeDays(-3)
                .build();

        mockMvc.perform(post("/api/v1/vendors")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("POST /api/v1/vendors/{id}/products returns 400 when validTo is before validFrom")
    void addVendorProductRejectsInvertedValidityDates() throws Exception {
        VendorProductRequest req = VendorProductRequest.builder()
                .productId("p-1")
                .unitPrice(new BigDecimal("10.00"))
                .validFrom(LocalDate.of(2026, 6, 1))
                .validTo(LocalDate.of(2026, 5, 1))
                .build();

        mockMvc.perform(post("/api/v1/vendors/v-1/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isBadRequest());
    }
}
