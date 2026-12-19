package ali.ragab.saas_multi_tennant_app.mappers;

import ali.ragab.saas_multi_tennant_app.entities.KnowledgeDocument;
import ali.ragab.saas_multi_tennant_app.responses.KnowledgeDocumentResponse;
import org.springframework.stereotype.Component;

@Component
public class KnowledgeDocumentMapper {

    public KnowledgeDocumentResponse toResponse(final KnowledgeDocument document, final long chunkCount) {
        return KnowledgeDocumentResponse.builder()
                .id(document.getId())
                .sourceType(document.getSourceType())
                .sourceRefId(document.getSourceRefId())
                .vendorId(document.getVendorId())
                .sku(document.getSku())
                .title(document.getTitle())
                .contentHash(document.getContentHash())
                .docDate(document.getDocDate())
                .status(document.getStatus())
                .error(document.getError())
                .chunkCount(chunkCount)
                .createdAt(document.getCreatedAt())
                .updatedAt(document.getUpdatedAt())
                .createdBy(document.getCreatedBy())
                .updatedBy(document.getUpdatedBy())
                .build();
    }
}
