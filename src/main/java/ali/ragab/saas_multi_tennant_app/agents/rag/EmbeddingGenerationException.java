package ali.ragab.saas_multi_tennant_app.agents.rag;

import ali.ragab.saas_multi_tennant_app.exceptions.BusinessException;

public class EmbeddingGenerationException extends BusinessException {

    public EmbeddingGenerationException(final String message) {
        super(message);
    }

    public EmbeddingGenerationException(final String message, final Throwable cause) {
        super(message);
        initCause(cause);
    }
}
