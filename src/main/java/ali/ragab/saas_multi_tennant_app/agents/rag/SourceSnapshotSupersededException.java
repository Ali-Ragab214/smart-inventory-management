package ali.ragab.saas_multi_tennant_app.agents.rag;

public class SourceSnapshotSupersededException extends RuntimeException {
    public SourceSnapshotSupersededException() {
        super("Knowledge source changed while ingestion was being prepared");
    }
}
