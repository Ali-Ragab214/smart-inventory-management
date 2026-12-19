package ali.ragab.saas_multi_tennant_app.controllers;

import ali.ragab.saas_multi_tennant_app.agents.rag.KnowledgeSourceType;
import ali.ragab.saas_multi_tennant_app.common.PageResponse;
import ali.ragab.saas_multi_tennant_app.requests.KnowledgeReindexRequest;
import ali.ragab.saas_multi_tennant_app.requests.KnowledgeUploadRequest;
import ali.ragab.saas_multi_tennant_app.responses.KnowledgeDocumentResponse;
import ali.ragab.saas_multi_tennant_app.responses.KnowledgeReindexResponse;
import ali.ragab.saas_multi_tennant_app.services.KnowledgeDocumentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/knowledge")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('COMPANY_ADMIN','ADMINISTRATOR')")
@Tag(name = "Knowledge", description = "Tenant-scoped RAG knowledge document management and reindexing API")
public class KnowledgeController {

    private final KnowledgeDocumentService knowledgeDocumentService;

    @PostMapping(value = "/documents", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Upload and ingest a contract document",
            description = "Validates and extracts text from PDF/DOCX/TXT contract uploads, chunks, embeds, and stores vectors in the tenant schema.")
    public ResponseEntity<KnowledgeDocumentResponse> upload(
            @Valid @ModelAttribute final KnowledgeUploadRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(knowledgeDocumentService.upload(request));
    }

    @GetMapping("/documents")
    @Operation(summary = "List knowledge documents",
            description = "Returns a paginated list of active knowledge documents optionally filtered by sourceType, vendorId, and sku.")
    public ResponseEntity<PageResponse<KnowledgeDocumentResponse>> findAll(
            @RequestParam(name = "sourceType", required = false) final KnowledgeSourceType sourceType,
            @RequestParam(name = "vendorId", required = false) final String vendorId,
            @RequestParam(name = "sku", required = false) final String sku,
            @RequestParam(name = "page", defaultValue = "0") final int page,
            @RequestParam(name = "size", defaultValue = "10") final int size
    ) {
        return ResponseEntity.ok(knowledgeDocumentService.findAll(sourceType, vendorId, sku, page, size));
    }

    @GetMapping("/documents/{id}")
    @Operation(summary = "Get knowledge document by ID",
            description = "Returns document metadata, ingestion status, error details (if failed), and active chunk count.")
    public ResponseEntity<KnowledgeDocumentResponse> findById(
            @PathVariable("id") final String id
    ) {
        return ResponseEntity.ok(knowledgeDocumentService.findById(id));
    }

    @DeleteMapping("/documents/{id}")
    @Operation(summary = "Delete a knowledge document",
            description = "Deletes the document's chunks and soft-deletes the knowledge document within the active tenant schema.")
    public ResponseEntity<Void> delete(
            @PathVariable("id") final String id
    ) {
        knowledgeDocumentService.delete(id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/documents/{id}/reingest")
    @Operation(summary = "Re-ingest a knowledge document",
            description = "Re-chunks and re-embeds the document while preserving prior good chunks if re-ingestion fails.")
    public ResponseEntity<KnowledgeDocumentResponse> reingest(
            @PathVariable("id") final String id
    ) {
        return ResponseEntity.ok(knowledgeDocumentService.reingest(id));
    }

    @PostMapping("/reindex")
    @Operation(summary = "Reindex tenant knowledge sources",
            description = "Reindexes all supported knowledge sources (or the requested sourceType) strictly within the active tenant schema.")
    public ResponseEntity<KnowledgeReindexResponse> reindex(
            @RequestBody(required = false) final KnowledgeReindexRequest request
    ) {
        return ResponseEntity.ok(knowledgeDocumentService.reindex(request));
    }
}
