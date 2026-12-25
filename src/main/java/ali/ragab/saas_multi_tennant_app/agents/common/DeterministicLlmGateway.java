package ali.ragab.saas_multi_tennant_app.agents.common;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
//this class is a demo to show how to implement a deterministic LLM gateway that does not rely on an external LLM service. It uses simple pattern matching and string manipulation to generate responses based on the input prompts.
/* يعني هو مش بيبحث في قاعدة البيانات بنفسه، ومش بيستخدم AI؛ هو بياخد المعلومات اللي الـ RAG pipeline جهزها له ويركب منها إجابة بسيطة*/
public class DeterministicLlmGateway implements LlmGateway {

    public static final String MODEL_NAME = "deterministic-template";
    public static final String NO_INFORMATION_ANSWER =
            "I don't have enough information in the available records to answer that.";

    private static final Pattern EXACT_PRICE_LINE = Pattern.compile("(?m)^EXACT_LAST_PURCHASE_PRICE:\\s*(.+)$");
    private static final Pattern CHUNK_BLOCK = Pattern.compile("(?m)^\\[(\\d+)]\\s*(.+)$");
    private static final int MAX_SNIPPET_CHARS = 240;

    @Override
    public String complete(final String systemPrompt, final String userPrompt) {
        if (userPrompt == null || userPrompt.isBlank()) {
            return NO_INFORMATION_ANSWER;
        }

        final Matcher exactPriceMatcher = EXACT_PRICE_LINE.matcher(userPrompt);
        final List<String> chunkSummaries = extractChunkSummaries(userPrompt);

        if (exactPriceMatcher.find()) {
            final String exactPriceFact = exactPriceMatcher.group(1).trim();
            if (!chunkSummaries.isEmpty()) {
                return "Based on the latest approved/finalized purchase order: "
                        + exactPriceFact + " Supporting context: " + chunkSummaries.getFirst();
            }
            return "Based on the latest approved/finalized purchase order: " + exactPriceFact;
        }

        if (chunkSummaries.isEmpty()) {
            return NO_INFORMATION_ANSWER;
        }

        final int limit = Math.min(2, chunkSummaries.size());
        return "Based on the available records: " + String.join(" ", chunkSummaries.subList(0, limit));
    }

    @Override
    public String completeJson(final String systemPrompt, final String userPrompt) {
        return "{}";
    }

    @Override
    public String modelName() {
        return MODEL_NAME;
    }

    private List<String> extractChunkSummaries(final String userPrompt) {
        final List<String> summaries = new ArrayList<>();
        final Matcher matcher = CHUNK_BLOCK.matcher(userPrompt);
        while (matcher.find()) {
            final String index = matcher.group(1);
            final String body = matcher.group(2).trim();
            if (body.isEmpty()) {
                continue;
            }
            final String trimmed = body.length() > MAX_SNIPPET_CHARS
                    ? body.substring(0, MAX_SNIPPET_CHARS).trim() + "..."
                    : body;
            summaries.add(trimmed + " [" + index + "]");
        }
        return summaries;
    }
}
