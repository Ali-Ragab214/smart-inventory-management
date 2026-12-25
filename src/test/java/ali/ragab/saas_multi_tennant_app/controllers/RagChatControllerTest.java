package ali.ragab.saas_multi_tennant_app.controllers;

import ali.ragab.saas_multi_tennant_app.agents.rag.RagChatService;
import ali.ragab.saas_multi_tennant_app.common.PageResponse;
import ali.ragab.saas_multi_tennant_app.exceptions.GlobalExceptionHandler;
import ali.ragab.saas_multi_tennant_app.exceptions.ResourceNotFoundException;
import ali.ragab.saas_multi_tennant_app.responses.RagChatResponse;
import ali.ragab.saas_multi_tennant_app.responses.RagQueryHistoryResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = RagChatController.class)
@AutoConfigureMockMvc(addFilters = false)
@ContextConfiguration(classes = {RagChatController.class, GlobalExceptionHandler.class})
class RagChatControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private RagChatService ragChatService;

    @Test
    @DisplayName("POST /api/v1/ai/chat returns 400 when question is blank")
    void chatValidationErrorOnBlankQuestion() throws Exception {
        mockMvc.perform(post("/api/v1/ai/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    @DisplayName("POST /api/v1/ai/chat returns grounded response with sources")
    void chatReturnsResponse() throws Exception {
        when(ragChatService.chat(any())).thenReturn(RagChatResponse.builder()
                .queryId("rq-1")
                .answer("12.5000 USD [1]")
                .grounded(true)
                .sources(List.of(RagChatResponse.SourceItem.builder()
                        .documentId("d-1")
                        .title("PO-2026-000010")
                        .chunkIndex(0)
                        .snippet("unit price 12.5000 USD")
                        .score(0.91)
                        .build()))
                .build());

        mockMvc.perform(post("/api/v1/ai/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"What did we last pay Acme for SKU-118?\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.queryId").value("rq-1"))
                .andExpect(jsonPath("$.grounded").value(true))
                .andExpect(jsonPath("$.sources[0].documentId").value("d-1"));
    }

    @Test
    @DisplayName("GET /api/v1/ai/chat/history returns paginated history")
    void historyReturnsPage() throws Exception {
        when(ragChatService.getHistory(0, 10)).thenReturn(PageResponse.<RagQueryHistoryResponse>builder()
                .content(List.of(RagQueryHistoryResponse.builder()
                        .queryId("rq-1")
                        .question("Q")
                        .answer("A")
                        .model("deterministic-template")
                        .sources(List.of())
                        .build()))
                .page(0)
                .size(10)
                .totalElements(1)
                .totalPages(1)
                .build());

        mockMvc.perform(get("/api/v1/ai/chat/history?page=0&size=10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].queryId").value("rq-1"));
    }

    @Test
    @DisplayName("GET /api/v1/ai/chat/{queryId} returns 404 when query is missing")
    void getByIdReturns404WhenMissing() throws Exception {
        when(ragChatService.getById("missing")).thenThrow(new ResourceNotFoundException("RAG query not found"));

        mockMvc.perform(get("/api/v1/ai/chat/missing"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }
}
