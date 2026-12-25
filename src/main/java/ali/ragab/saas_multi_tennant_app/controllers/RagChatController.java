package ali.ragab.saas_multi_tennant_app.controllers;

import ali.ragab.saas_multi_tennant_app.agents.rag.RagChatService;
import ali.ragab.saas_multi_tennant_app.common.PageResponse;
import ali.ragab.saas_multi_tennant_app.requests.RagChatRequest;
import ali.ragab.saas_multi_tennant_app.responses.RagChatResponse;
import ali.ragab.saas_multi_tennant_app.responses.RagQueryHistoryResponse;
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
@RequestMapping("/api/v1/ai/chat")
@RequiredArgsConstructor
@Tag(name = "AI Chat", description = "Read-only tenant-scoped RAG chat assistant and audit history")
public class RagChatController {

    private final RagChatService ragChatService;

    @PostMapping
    @PreAuthorize("hasAnyRole('COMPANY_ADMIN','ADMINISTRATOR','SALES_OPERATOR','USER')")
    @Operation(summary = "Ask the RAG chat assistant",
            description = "Answers questions strictly from tenant-scoped knowledge chunks and exact SQL PO prices when applicable. Returns sources and refuses unanswerable questions.")
    public ResponseEntity<RagChatResponse> chat(@Valid @RequestBody final RagChatRequest request) {
        return ResponseEntity.ok(ragChatService.chat(request));
    }

    @GetMapping("/history")
    @PreAuthorize("hasAnyRole('COMPANY_ADMIN','ADMINISTRATOR')")
    @Operation(summary = "List RAG chat history",
            description = "Returns paginated past RAG queries with surviving source metadata for the active tenant.")
    public ResponseEntity<PageResponse<RagQueryHistoryResponse>> history(
            @RequestParam(name = "page", defaultValue = "0") final int page,
            @RequestParam(name = "size", defaultValue = "10") final int size) {
        return ResponseEntity.ok(ragChatService.getHistory(page, size));
    }

    @GetMapping("/{queryId}")
    @PreAuthorize("hasAnyRole('COMPANY_ADMIN','ADMINISTRATOR')")
    @Operation(summary = "Get a past RAG chat query",
            description = "Returns the stored question, answer, model metadata, and surviving sources for the active tenant.")
    public ResponseEntity<RagQueryHistoryResponse> getById(@PathVariable("queryId") final String queryId) {
        return ResponseEntity.ok(ragChatService.getById(queryId));
    }
}
