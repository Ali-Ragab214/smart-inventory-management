package ali.ragab.saas_multi_tennant_app.agents.rag;

import ali.ragab.saas_multi_tennant_app.exceptions.InvalidRequestException;

import java.util.Arrays;

//this record represent the required data to store a chunk in the vector store
public record VectorChunkWrite(
        String documentId,
        int chunkIndex,
        String content,
        int tokenCount,
        KnowledgeSourceType expectedSourceType,
        float[] embedding
) {
    public VectorChunkWrite {
        if (documentId == null || documentId.isBlank()) {
            throw new InvalidRequestException("Knowledge document id is required");
        }
        if (chunkIndex < 0) {
            throw new InvalidRequestException("Chunk index must not be negative");
        }
        if (content == null || content.isBlank()) {
            throw new InvalidRequestException("Chunk content must not be blank");
        }
        if (tokenCount < 0) {
            throw new InvalidRequestException("Chunk token count must not be negative");
        }
        if (expectedSourceType == null) {
            throw new InvalidRequestException("Expected knowledge source type is required");
        }
        if (embedding == null || embedding.length == 0) {
            throw new InvalidRequestException("Embedding must not be empty");
        }
        embedding = Arrays.copyOf(embedding, embedding.length);
    }

    @Override
    public float[] embedding() {
        return Arrays.copyOf(embedding, embedding.length);
    }
}
