package ali.ragab.saas_multi_tennant_app.agents.rag.ingest;

import org.springframework.stereotype.Component;

@Component
public class TextNormalizer {

    public String normalize(final String text) {
        if (text == null || text.isBlank()) {
            return "";
        }

        final String lineEndingsNormalized = text.replace("\r\n", "\n").replace('\r', '\n');
        final StringBuilder cleaned = new StringBuilder(lineEndingsNormalized.length());
        lineEndingsNormalized.codePoints().forEach(codePoint -> {
            if (codePoint == 0) {
                return;
            }
            if (Character.getType(codePoint) == Character.CONTROL
                    && codePoint != '\n' && codePoint != '\t' && codePoint != '\f') {
                return;
            }
            cleaned.appendCodePoint(codePoint);
        });

        final String[] lines = cleaned.toString().split("\\n", -1);
        final StringBuilder normalized = new StringBuilder(cleaned.length());
        int consecutiveBlankLines = 0;
        for (final String line : lines) {
            final String normalizedLine = line.replaceAll("[\\t\\f ]+", " ").strip();
            if (normalizedLine.isEmpty()) {
                if (consecutiveBlankLines++ == 0 && !normalized.isEmpty()) {
                    normalized.append("\n\n");
                }
                continue;
            }
            consecutiveBlankLines = 0;
            if (!normalized.isEmpty() && !normalized.toString().endsWith("\n\n")) {
                normalized.append('\n');
            }
            normalized.append(normalizedLine);
        }
        return normalized.toString().strip();
    }
}
