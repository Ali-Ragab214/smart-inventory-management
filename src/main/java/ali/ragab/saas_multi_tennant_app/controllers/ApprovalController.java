package ali.ragab.saas_multi_tennant_app.controllers;

import ali.ragab.saas_multi_tennant_app.agents.common.AgentType;
import ali.ragab.saas_multi_tennant_app.agents.common.ApprovalStatus;
import ali.ragab.saas_multi_tennant_app.common.PageResponse;
import ali.ragab.saas_multi_tennant_app.requests.ApprovalDecisionRequest;
import ali.ragab.saas_multi_tennant_app.responses.ApprovalResponse;
import ali.ragab.saas_multi_tennant_app.services.ApprovalService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/approvals")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('COMPANY_ADMIN','ADMINISTRATOR')")
@Tag(name = "Approvals", description = "Human-in-the-loop approval queue API")
public class ApprovalController {

    private final ApprovalService approvalService;

    @GetMapping
    @Operation(summary = "List approval requests", description = "Returns paginated approval requests filtered by status and agentType")
    public ResponseEntity<PageResponse<ApprovalResponse>> findAll(
            @RequestParam(name = "status", required = false) final ApprovalStatus status,
            @RequestParam(name = "agentType", required = false) final AgentType agentType,
            @RequestParam(name = "page", defaultValue = "0") final int page,
            @RequestParam(name = "size", defaultValue = "10") final int size
    ) {
        return ResponseEntity.ok(approvalService.findAll(status, agentType, page, size));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get approval request details", description = "Returns approval details including linked run, ordered logs, and target summary")
    public ResponseEntity<ApprovalResponse> findById(
            @PathVariable("id") final String id
    ) {
        return ResponseEntity.ok(approvalService.findById(id));
    }

    @PostMapping("/{id}/approve")
    @Operation(summary = "Approve a pending approval request", description = "Optionally accepts editedPayload and note; dispatches handler after commit")
    public ResponseEntity<ApprovalResponse> approve(
            @PathVariable("id") final String id,
            @Valid @RequestBody(required = false) final ApprovalDecisionRequest request
    ) {
        approvalService.approve(id, request);
        return ResponseEntity.ok(approvalService.findById(id));
    }

    @PostMapping("/{id}/reject")
    @Operation(summary = "Reject a pending approval request", description = "Requires a rejection note; dispatches rejection to handler after commit")
    public ResponseEntity<ApprovalResponse> reject(
            @PathVariable("id") final String id,
            @Valid @RequestBody final ApprovalDecisionRequest request
    ) {
        approvalService.reject(id, request);
        return ResponseEntity.ok(approvalService.findById(id));
    }
}
