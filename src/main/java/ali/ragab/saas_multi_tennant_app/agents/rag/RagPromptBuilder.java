package ali.ragab.saas_multi_tennant_app.agents.rag;

import ali.ragab.saas_multi_tennant_app.responses.RagChatResponse;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
//responsible for building the system and user prompts for the RAG agent, including selecting relevant chunks of context and formatting them appropriately.
//just prepare the prompt to the LLM
@Component
public class RagPromptBuilder {

    public static final int MAX_CHUNK_CHARS = 1200;
    //the whole prompt should not exceed 8000 characters, including the system prompt, user prompt, and context chunks. This limit is set to ensure that the prompt remains within the token limits of most LLMs and to maintain performance.
    public static final int MAX_TOTAL_CONTEXT_CHARS = 8000;

    private static final String SYSTEM_PROMPT_PATH = "prompts/rag-answer-v1.st";

    private final String systemPrompt;

    public RagPromptBuilder() {
        this.systemPrompt = loadSystemPrompt();
    }

    public String systemPrompt() {
        return systemPrompt;
    }

    public List<RetrievedChunk> selectChunksForContext(final List<RetrievedChunk> chunks) {
        if (chunks == null || chunks.isEmpty()) {
            return List.of();
        }
        final List<RetrievedChunk> included = new ArrayList<>();
        int usedChars = 0;
        for (final RetrievedChunk chunk : chunks) {
            final String line = formatChunkLine(included.size() + 1, chunk);
            if (usedChars + line.length() > MAX_TOTAL_CONTEXT_CHARS) {
                break;
            }
            included.add(chunk);
            usedChars += line.length();
        }
        return included;
    }

    public String buildUserPrompt(
            final String question,
            final List<RetrievedChunk> chunks,
            final RagChatResponse.ExactLastPrice exactLastPrice) {
        final StringBuilder sb = new StringBuilder();
        sb.append("Question: ").append(sanitize(question)).append("\n\n");

        if (exactLastPrice != null) {
            sb.append("EXACT_LAST_PURCHASE_PRICE: ")
                    .append(exactLastPrice.getUnitPrice().toPlainString())
                    .append(' ')
                    .append(exactLastPrice.getCurrency())
                    .append(" on ")
                    .append(exactLastPrice.getPoReference());
            if (exactLastPrice.getPoDate() != null) {
                sb.append(" (").append(exactLastPrice.getPoDate()).append(')');
            }
            sb.append("\n\n");
        }

        sb.append("Context:\n");
        final List<RetrievedChunk> included = selectChunksForContext(chunks);
        for (int i = 0; i < included.size(); i++) {
            sb.append(formatChunkLine(i + 1, included.get(i)));
        }
        return sb.toString().trim();
    }

    private String formatChunkLine(final int citationIndex, final RetrievedChunk chunk) {
        final String content = sanitize(chunk.content());
        final String truncated = content.length() > MAX_CHUNK_CHARS
                ? content.substring(0, MAX_CHUNK_CHARS).trim() + "..."
                : content;
        return "[" + citationIndex + "] " + truncated + "\n";
    }

    public String sanitize(final String input) {
        if (input == null) {
            return "";
        }
        final StringBuilder cleaned = new StringBuilder(input.length());
        for (int i = 0; i < input.length(); i++) {
            final char c = input.charAt(i);
            if (c == '\n' || c == '\r' || c == '\t') {
                cleaned.append(' ');
            } else if (!Character.isISOControl(c)) {
                cleaned.append(c);
            }
        }
        return cleaned.toString().replaceAll("\\s+", " ").trim();
    }

    private String loadSystemPrompt() {
        try {
            return new ClassPathResource(SYSTEM_PROMPT_PATH)
                    .getContentAsString(StandardCharsets.UTF_8)
                    .trim();
        } catch (final IOException ex) {
            throw new IllegalStateException("Failed to load RAG system prompt template: " + SYSTEM_PROMPT_PATH, ex);
        }
    }
}
