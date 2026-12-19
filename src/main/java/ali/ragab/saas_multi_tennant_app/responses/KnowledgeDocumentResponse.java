package ali.ragab.saas_multi_tennant_app.responses;

import ali.ragab.saas_multi_tennant_app.agents.rag.KnowledgeDocumentStatus;
import ali.ragab.saas_multi_tennant_app.agents.rag.KnowledgeSourceType;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class KnowledgeDocumentResponse {

    private String id;
    private KnowledgeSourceType sourceType;
    private String sourceRefId;
    private String vendorId;
    private String sku;
    private String title;
    private String contentHash;
    private LocalDate docDate;
    private KnowledgeDocumentStatus status;
    private String error;
    private long chunkCount;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private String createdBy;
    private String updatedBy;
}
