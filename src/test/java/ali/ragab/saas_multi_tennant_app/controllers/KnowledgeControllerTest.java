package ali.ragab.saas_multi_tennant_app.controllers;

import ali.ragab.saas_multi_tennant_app.agents.rag.KnowledgeDocumentStatus;
import ali.ragab.saas_multi_tennant_app.agents.rag.KnowledgeSourceType;
import ali.ragab.saas_multi_tennant_app.common.PageResponse;
import ali.ragab.saas_multi_tennant_app.exceptions.ConflictException;
import ali.ragab.saas_multi_tennant_app.exceptions.GlobalExceptionHandler;
import ali.ragab.saas_multi_tennant_app.exceptions.InvalidRequestException;
import ali.ragab.saas_multi_tennant_app.requests.KnowledgeReindexRequest;
import ali.ragab.saas_multi_tennant_app.requests.KnowledgeUploadRequest;
import ali.ragab.saas_multi_tennant_app.responses.KnowledgeDocumentResponse;
import ali.ragab.saas_multi_tennant_app.responses.KnowledgeReindexResponse;
import ali.ragab.saas_multi_tennant_app.services.KnowledgeDocumentService;
import jakarta.persistence.EntityNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class KnowledgeControllerTest {

    private KnowledgeDocumentService service;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        service = mock(KnowledgeDocumentService.class);
        mockMvc = MockMvcBuilders
                .standaloneSetup(new KnowledgeController(service))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    @DisplayName("POST /api/v1/knowledge/documents returns 201 with uploaded contract response")
    void uploadReturns201() throws Exception {
        final MockMultipartFile file = new MockMultipartFile(
                "file", "msa.txt", "text/plain", "Terms".getBytes(StandardCharsets.UTF_8));
        when(service.upload(any(KnowledgeUploadRequest.class))).thenReturn(KnowledgeDocumentResponse.builder()
                .id("doc-1")
                .sourceType(KnowledgeSourceType.CONTRACT)
                .vendorId("v-1")
                .sku("SKU-118")
                .docDate(LocalDate.of(2026, 1, 15))
                .title("MSA 2026")
                .status(KnowledgeDocumentStatus.READY)
                .chunkCount(2L)
                .build());

        mockMvc.perform(multipart("/api/v1/knowledge/documents")
                        .file(file)
                        .param("sourceType", "CONTRACT")
                        .param("vendorId", "v-1")
                        .param("sku", "SKU-118")
                        .param("docDate", "2026-01-15")
                        .param("title", "MSA 2026"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value("doc-1"))
                .andExpect(jsonPath("$.sourceType").value("CONTRACT"))
                .andExpect(jsonPath("$.status").value("READY"))
                .andExpect(jsonPath("$.chunkCount").value(2));
    }

    @Test
    @DisplayName("POST /api/v1/knowledge/documents returns 400 when file or sourceType is missing")
    void uploadValidationReturns400() throws Exception {
        mockMvc.perform(multipart("/api/v1/knowledge/documents")
                        .param("sourceType", "CONTRACT"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("GET /api/v1/knowledge/documents returns filtered paginated documents")
    void listReturnsPage() throws Exception {
        when(service.findAll(KnowledgeSourceType.CONTRACT, "v-1", "SKU-118", 0, 10))
                .thenReturn(PageResponse.<KnowledgeDocumentResponse>builder()
                        .content(List.of(KnowledgeDocumentResponse.builder()
                                .id("doc-1").sourceType(KnowledgeSourceType.CONTRACT)
                                .vendorId("v-1").sku("SKU-118").status(KnowledgeDocumentStatus.READY)
                                .chunkCount(3L).build()))
                        .page(0).size(10).totalElements(1).totalPages(1).build());

        mockMvc.perform(get("/api/v1/knowledge/documents")
                        .param("sourceType", "CONTRACT")
                        .param("vendorId", "v-1")
                        .param("sku", "SKU-118"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value("doc-1"))
                .andExpect(jsonPath("$.content[0].chunkCount").value(3));
    }

    @Test
    @DisplayName("GET /api/v1/knowledge/documents/{id} returns 200 and 404 when missing")
    void getByIdAndNotFound() throws Exception {
        when(service.findById("doc-1")).thenReturn(KnowledgeDocumentResponse.builder()
                .id("doc-1").status(KnowledgeDocumentStatus.READY).chunkCount(1L).build());
        when(service.findById("missing")).thenThrow(new EntityNotFoundException("Knowledge document not found"));

        mockMvc.perform(get("/api/v1/knowledge/documents/doc-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("doc-1"))
                .andExpect(jsonPath("$.chunkCount").value(1));

        mockMvc.perform(get("/api/v1/knowledge/documents/missing"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("DELETE /api/v1/knowledge/documents/{id} returns 204 and 404 when missing")
    void deleteReturns204() throws Exception {
        doNothing().when(service).delete("doc-1");
        doThrow(new EntityNotFoundException("Knowledge document not found")).when(service).delete("missing");

        mockMvc.perform(delete("/api/v1/knowledge/documents/doc-1"))
                .andExpect(status().isNoContent());
        verify(service).delete("doc-1");

        mockMvc.perform(delete("/api/v1/knowledge/documents/missing"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("POST /api/v1/knowledge/documents/{id}/reingest returns status and maps 409")
    void reingestReturns200And409() throws Exception {
        when(service.reingest("doc-1")).thenReturn(KnowledgeDocumentResponse.builder()
                .id("doc-1").status(KnowledgeDocumentStatus.READY).chunkCount(2L).build());
        when(service.reingest("doc-tr")).thenThrow(new ConflictException("Negotiation transcript re-ingestion is not available until P7-T1"));

        mockMvc.perform(post("/api/v1/knowledge/documents/doc-1/reingest"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READY"));

        mockMvc.perform(post("/api/v1/knowledge/documents/doc-tr/reingest"))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("POST /api/v1/knowledge/reindex supports JSON body, empty body, and 400 validation")
    void reindexReturnsSummary() throws Exception {
        when(service.reindex(any())).thenReturn(KnowledgeReindexResponse.builder()
                .sourceType(KnowledgeSourceType.STOCK_REPORT)
                .processedCount(4).readyCount(3).failedCount(1).skippedCount(0).deletedCount(0).build());

        mockMvc.perform(post("/api/v1/knowledge/reindex")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sourceType\":\"STOCK_REPORT\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sourceType").value("STOCK_REPORT"))
                .andExpect(jsonPath("$.processedCount").value(4))
                .andExpect(jsonPath("$.readyCount").value(3))
                .andExpect(jsonPath("$.failedCount").value(1));

        mockMvc.perform(post("/api/v1/knowledge/reindex"))
                .andExpect(status().isOk());

        when(service.reindex(any(KnowledgeReindexRequest.class)))
                .thenThrow(new InvalidRequestException("Negotiation transcripts are not available until P7-T1"));
        mockMvc.perform(post("/api/v1/knowledge/reindex")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sourceType\":\"NEGOTIATION_TRANSCRIPT\"}"))
                .andExpect(status().isBadRequest());
    }
}
