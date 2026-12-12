package ali.ragab.saas_multi_tennant_app.agents.rag.ingest;

import org.springframework.stereotype.Component;

import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.ArrayList;
import java.util.List;

@Component
public class TokenEstimator {

    private static final Pattern TOKEN_PATTERN = Pattern.compile("[\\p{L}][\\p{L}\\p{N}_-]*|\\p{N}+|[^\\s]");

    public int estimate(final String text) {
        if (text == null || text.isBlank()) {
            return 0;
        }
        final Matcher matcher = TOKEN_PATTERN.matcher(text);
        int count = 0;
        while (matcher.find()) {
            count++;
        }
        return count;
    }

    public String tail(final String text, final int maximumTokens) {
        if (text == null || text.isBlank() || maximumTokens <= 0) {
            return "";
        }
        final Matcher matcher = TOKEN_PATTERN.matcher(text);
        final List<Integer> starts = new ArrayList<>();
        while (matcher.find()) {
            starts.add(matcher.start());
        }
        return starts.size() <= maximumTokens
                ? text.strip()
                : text.substring(starts.get(starts.size() - maximumTokens)).strip();
    }
}
