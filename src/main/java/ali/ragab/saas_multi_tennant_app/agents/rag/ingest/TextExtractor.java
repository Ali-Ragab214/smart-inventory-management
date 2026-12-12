package ali.ragab.saas_multi_tennant_app.agents.rag.ingest;

public interface TextExtractor {

    String extract(ValidatedUpload upload);
}
