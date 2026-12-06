package ali.ragab.saas_multi_tennant_app.controllers;

import ali.ragab.saas_multi_tennant_app.agents.common.AgentRunStatus;
import ali.ragab.saas_multi_tennant_app.agents.common.AgentType;
import ali.ragab.saas_multi_tennant_app.common.PageResponse;
import ali.ragab.saas_multi_tennant_app.exceptions.GlobalExceptionHandler;
import ali.ragab.saas_multi_tennant_app.responses.AgentRunLogResponse;
import ali.ragab.saas_multi_tennant_app.responses.AgentRunResponse;
import ali.ragab.saas_multi_tennant_app.services.AgentRunService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AgentRunControllerTest {

    private AgentRunService agentRunService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        agentRunService = mock(AgentRunService.class);
        mockMvc = MockMvcBuilders
                .standaloneSetup(new AgentRunController(agentRunService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    @DisplayName("GET /api/v1/agent-runs returns paginated runs")
    void findAllReturnsPage() throws Exception {
        when(agentRunService.findAll(AgentType.PURCHASE_ORDER, AgentRunStatus.WAITING_APPROVAL, 0, 10))
                .thenReturn(PageResponse.<AgentRunResponse>builder()
                        .content(List.of(AgentRunResponse.builder()
                                .id("run-1").agentType(AgentType.PURCHASE_ORDER)
                                .status(AgentRunStatus.WAITING_APPROVAL).build()))
                        .page(0).size(10).totalElements(1).totalPages(1).build());

        mockMvc.perform(get("/api/v1/agent-runs")
                        .param("agentType", "PURCHASE_ORDER")
                        .param("status", "WAITING_APPROVAL"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value("run-1"));
    }

    @Test
    @DisplayName("GET /api/v1/agent-runs/{runId}/logs returns ordered log entries")
    void findLogsReturnsList() throws Exception {
        when(agentRunService.findLogs("run-1")).thenReturn(List.of(
                AgentRunLogResponse.builder().id("l-1").stepNumber(1).stepName("VALIDATE").status("SUCCESS").build(),
                AgentRunLogResponse.builder().id("l-2").stepNumber(2).stepName("PROPOSE").status("SUCCESS").build()
        ));

        mockMvc.perform(get("/api/v1/agent-runs/run-1/logs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].stepNumber").value(1))
                .andExpect(jsonPath("$[1].stepNumber").value(2));
    }
}
