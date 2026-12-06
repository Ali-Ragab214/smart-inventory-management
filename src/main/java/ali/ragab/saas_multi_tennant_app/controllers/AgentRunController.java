package ali.ragab.saas_multi_tennant_app.controllers;

import ali.ragab.saas_multi_tennant_app.agents.common.AgentRunStatus;
import ali.ragab.saas_multi_tennant_app.agents.common.AgentType;
import ali.ragab.saas_multi_tennant_app.common.PageResponse;
import ali.ragab.saas_multi_tennant_app.responses.AgentRunLogResponse;
import ali.ragab.saas_multi_tennant_app.responses.AgentRunResponse;
import ali.ragab.saas_multi_tennant_app.services.AgentRunService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/agent-runs")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('COMPANY_ADMIN','ADMINISTRATOR')")
@Tag(name = "Agent Runs", description = "Agent execution tracking and append-only audit log API")
public class AgentRunController {

    private final AgentRunService agentRunService;

    @GetMapping
    @Operation(summary = "List agent runs", description = "Returns paginated agent runs filtered by agentType and status")
    public ResponseEntity<PageResponse<AgentRunResponse>> findAll(
            @RequestParam(name = "agentType", required = false) final AgentType agentType,
            @RequestParam(name = "status", required = false) final AgentRunStatus status,
            @RequestParam(name = "page", defaultValue = "0") final int page,
            @RequestParam(name = "size", defaultValue = "10") final int size
    ) {
        return ResponseEntity.ok(agentRunService.findAll(agentType, status, page, size));
    }

    @GetMapping("/{runId}")
    @Operation(summary = "Get agent run details", description = "Returns run metadata with ordered logs and related approvals")
    public ResponseEntity<AgentRunResponse> findById(
            @PathVariable("runId") final String runId
    ) {
        return ResponseEntity.ok(agentRunService.findById(runId));
    }

    @GetMapping("/{runId}/logs")
    @Operation(summary = "Get ordered audit logs for an agent run")
    public ResponseEntity<List<AgentRunLogResponse>> findLogs(
            @PathVariable("runId") final String runId
    ) {
        return ResponseEntity.ok(agentRunService.findLogs(runId));
    }
}
