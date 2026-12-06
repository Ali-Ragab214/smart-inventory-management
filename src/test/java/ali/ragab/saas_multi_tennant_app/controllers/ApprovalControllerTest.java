package ali.ragab.saas_multi_tennant_app.controllers;

import ali.ragab.saas_multi_tennant_app.agents.common.AgentType;
import ali.ragab.saas_multi_tennant_app.agents.common.ApprovalStatus;
import ali.ragab.saas_multi_tennant_app.common.PageResponse;
import ali.ragab.saas_multi_tennant_app.exceptions.GlobalExceptionHandler;
import ali.ragab.saas_multi_tennant_app.exceptions.InvalidRequestException;
import ali.ragab.saas_multi_tennant_app.requests.ApprovalDecisionRequest;
import ali.ragab.saas_multi_tennant_app.responses.ApprovalResponse;
import ali.ragab.saas_multi_tennant_app.services.ApprovalService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ApprovalControllerTest {

    private ApprovalService approvalService;
    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        approvalService = mock(ApprovalService.class);
        mockMvc = MockMvcBuilders
                .standaloneSetup(new ApprovalController(approvalService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    @DisplayName("GET /api/v1/approvals returns paginated approvals")
    void findAllReturnsPage() throws Exception {
        when(approvalService.findAll(ApprovalStatus.PENDING, AgentType.PURCHASE_ORDER, 0, 10))
                .thenReturn(PageResponse.<ApprovalResponse>builder()
                        .content(List.of(ApprovalResponse.builder()
                                .id("appr-1")
                                .agentType(AgentType.PURCHASE_ORDER)
                                .status(ApprovalStatus.PENDING)
                                .reasoning("Reorder needed")
                                .build()))
                        .page(0).size(10).totalElements(1).totalPages(1)
                        .build());

        mockMvc.perform(get("/api/v1/approvals")
                        .param("status", "PENDING")
                        .param("agentType", "PURCHASE_ORDER"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value("appr-1"))
                .andExpect(jsonPath("$.content[0].reasoning").value("Reorder needed"));
    }

    @Test
    @DisplayName("POST /api/v1/approvals/{id}/approve returns 200 with updated approval")
    void approveReturns200() throws Exception {
        final ApprovalDecisionRequest req = ApprovalDecisionRequest.builder()
                .editedPayload(objectMapper.readTree("{\"quantity\":15}"))
                .note("Approved with adjustment")
                .build();
        final ApprovalResponse approved = ApprovalResponse.builder()
                .id("appr-1").status(ApprovalStatus.APPROVED).processed(true).build();
        when(approvalService.approve(eq("appr-1"), any())).thenReturn(approved);
        when(approvalService.findById("appr-1")).thenReturn(approved);

        mockMvc.perform(post("/api/v1/approvals/appr-1/approve")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.processed").value(true));
    }

    @Test
    @DisplayName("Double approve returns 409 Conflict")
    void doubleApproveReturns409() throws Exception {
        when(approvalService.approve(eq("appr-1"), any()))
                .thenThrow(new IllegalStateException("Approval request appr-1 is already APPROVED"));

        mockMvc.perform(post("/api/v1/approvals/appr-1/approve")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("POST /api/v1/approvals/{id}/reject without note returns 400 Bad Request")
    void rejectWithoutNoteReturns400() throws Exception {
        when(approvalService.reject(eq("appr-1"), any()))
                .thenThrow(new InvalidRequestException("Rejection note is required"));

        mockMvc.perform(post("/api/v1/approvals/appr-1/reject")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"\"}"))
                .andExpect(status().isBadRequest());
    }
}
