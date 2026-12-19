package ali.ragab.saas_multi_tennant_app.agents.rag;

import ali.ragab.saas_multi_tennant_app.agents.rag.ingest.ChunkResult;
import ali.ragab.saas_multi_tennant_app.exceptions.InvalidRequestException;
import ali.ragab.saas_multi_tennant_app.properties.RagEmbeddingProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.stereotype.Component;

import java.util.Arrays;

@Component
@RequiredArgsConstructor
@Slf4j
public class ChunkEmbeddingGenerator {

    private final EmbeddingModel embeddingModel;
    private final RagEmbeddingProperties ragEmbeddingProperties;

    public float[] generate(final ChunkResult chunk) {
        if (chunk == null) {
            throw new InvalidRequestException("Chunk is required for embedding generation");
        }
        return generate(chunk.content());
    }

    public float[] generate(final String text) {
        if (text == null || text.isBlank()) {
            throw new InvalidRequestException("Embedding text must not be blank");
        }

        final float[] embedding;
        try {
            embedding = embeddingModel.embed(text);//here we are using the embedding model to generate the embedding for the given text
        } catch (final RuntimeException ex) {
            log.warn("Embedding provider failed to generate an embedding", ex);
            throw new EmbeddingGenerationException("Embedding generation failed", ex);
        }

        validateEmbedding(embedding);
        return Arrays.copyOf(embedding, embedding.length);
    }

    private void validateEmbedding(final float[] embedding) {
        if (embedding == null || embedding.length == 0) {
            throw new EmbeddingGenerationException("Embedding provider returned an empty embedding");
        }
        if (embedding.length != ragEmbeddingProperties.getEmbeddingDimension()) {
            throw new EmbeddingGenerationException("Embedding dimension does not match the configured dimension");
        }
        for (final float value : embedding) {
            if (!Float.isFinite(value)) {
                throw new EmbeddingGenerationException("Embedding provider returned a non-finite value");
            }
        }
    }
}
