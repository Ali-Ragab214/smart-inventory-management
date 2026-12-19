package ali.ragab.saas_multi_tennant_app.services;

import ali.ragab.saas_multi_tennant_app.agents.rag.KnowledgeSourceType;
import ali.ragab.saas_multi_tennant_app.common.PageResponse;
import ali.ragab.saas_multi_tennant_app.requests.KnowledgeReindexRequest;
import ali.ragab.saas_multi_tennant_app.requests.KnowledgeUploadRequest;
import ali.ragab.saas_multi_tennant_app.responses.KnowledgeDocumentResponse;
import ali.ragab.saas_multi_tennant_app.responses.KnowledgeReindexResponse;

public interface KnowledgeDocumentService {

    KnowledgeDocumentResponse upload(KnowledgeUploadRequest request);

    PageResponse<KnowledgeDocumentResponse> findAll(
            KnowledgeSourceType sourceType,
            String vendorId,
            String sku,
            int page,
            int size);

    KnowledgeDocumentResponse findById(String id);

    void delete(String id);

    KnowledgeDocumentResponse reingest(String id);

    KnowledgeReindexResponse reindex(KnowledgeReindexRequest request);
}
