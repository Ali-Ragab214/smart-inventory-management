package ali.ragab.saas_multi_tennant_app.agents.rag;

import ali.ragab.saas_multi_tennant_app.agents.rag.ingest.ChunkResult;
import ali.ragab.saas_multi_tennant_app.agents.rag.ingest.ValidatedUpload;

import java.util.List;

/** Coordinates preparation and atomic persistence of tenant knowledge chunks. */
public interface KnowledgeIngestionService {

    void ingestContract(String documentId, ValidatedUpload upload);

    void ingestPreparedDocument(String documentId, String content, List<ChunkResult> chunks);

    void ingestSourceSnapshot(String documentId, KnowledgeSourceSnapshot snapshot);
}
