package ali.ragab.saas_multi_tennant_app.agents.rag.ingest;

import ali.ragab.saas_multi_tennant_app.agents.rag.KnowledgeSourceType;
import ali.ragab.saas_multi_tennant_app.exceptions.InvalidRequestException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

@Component
@RequiredArgsConstructor
public class SectionChunker {

    private static final int TARGET_TOKENS = 700;
    private static final int MAX_TOKENS = 800;
    private static final int OVERLAP_TOKENS = 80;
    private static final Pattern NUMBERED_HEADING = Pattern.compile("^(?:\\d+(?:\\.\\d+)*[.)]?|[A-Z])[\\s.)-]+.+$");
    private static final Pattern MARKDOWN_HEADING = Pattern.compile("^#{1,6}\\s+.+$");

    private final TextNormalizer textNormalizer;
    private final TokenEstimator tokenEstimator;

    public List<ChunkResult> chunk(
            final String contractText,
            final String vendorId,
            final String sku,
            final LocalDate documentDate) {
        final String normalized = textNormalizer.normalize(contractText);
        if (normalized.isBlank()) {
            throw new InvalidRequestException("Contract text must not be empty");
        }

        final List<String> sections = sections(normalized);
        final List<String> baseChunks = new ArrayList<>();
        final StringBuilder current = new StringBuilder();
        for (final String section : sections) {
            appendSection(section, current, baseChunks);
        }
        flush(current, baseChunks);

        final List<ChunkResult> results = new ArrayList<>();
        String previous = null;
        for (final String baseChunk : baseChunks) {
            final String overlap = previous == null ? "" : tokenEstimator.tail(previous, OVERLAP_TOKENS);
            final String content = overlap.isBlank()
                    ? baseChunk
                    : "Context from previous section:\n" + overlap + "\n\n" + baseChunk;
            results.add(new ChunkResult(
                    content,
                    results.size(),
                    tokenEstimator.estimate(content),
                    KnowledgeSourceType.CONTRACT,
                    vendorId,
                    sku,
                    documentDate));
            previous = baseChunk;
        }
        return results;
    }

    private List<String> sections(final String normalized) {
        final List<String> sections = new ArrayList<>();
        final StringBuilder current = new StringBuilder();
        for (final String line : normalized.split("\\n")) {
            if (isHeading(line) && !current.isEmpty()) {
                sections.add(current.toString().strip());
                current.setLength(0);
            }
            if (!current.isEmpty()) {
                current.append('\n');
            }
            current.append(line);
        }
        if (!current.isEmpty()) {
            sections.add(current.toString().strip());
        }
        return sections;
    }

    private boolean isHeading(final String line) {
        final String candidate = line.strip();
        if (candidate.isEmpty() || tokenEstimator.estimate(candidate) > 18) {
            return false;
        }
        if (MARKDOWN_HEADING.matcher(candidate).matches() || NUMBERED_HEADING.matcher(candidate).matches()) {
            return true;
        }
        return candidate.length() >= 4
                && candidate.equals(candidate.toUpperCase())
                && candidate.chars().anyMatch(Character::isLetter);
    }

    private void appendSection(final String section, final StringBuilder current, final List<String> chunks) {
        for (final String part : splitToTarget(section)) {
            final int candidateTokens = tokenEstimator.estimate(join(current, part));
            if (!current.isEmpty() && candidateTokens > TARGET_TOKENS) {
                flush(current, chunks);
            }
            if (tokenEstimator.estimate(part) > MAX_TOKENS) {
                for (final String forcedPart : splitToTarget(part)) {
                    if (!current.isEmpty()) {
                        flush(current, chunks);
                    }
                    current.append(forcedPart);
                    flush(current, chunks);
                }
                continue;
            }
            if (!current.isEmpty()) {
                current.append("\n\n");
            }
            current.append(part);
        }
    }

    private List<String> splitToTarget(final String text) {
        if (tokenEstimator.estimate(text) <= TARGET_TOKENS) {
            return List.of(text.strip());
        }
        final int firstLineBreak = text.indexOf('\n');
        final String firstLine = firstLineBreak < 0 ? text : text.substring(0, firstLineBreak).strip();
        final String heading = isHeading(firstLine) ? firstLine : null;
        final String body = heading == null ? text : text.substring(firstLineBreak + 1).strip();
        final int bodyTarget = heading == null ? TARGET_TOKENS : TARGET_TOKENS - tokenEstimator.estimate(heading);
        final List<String> parts = new ArrayList<>();
        final StringBuilder current = new StringBuilder();
        for (final String paragraph : body.split("\\n\\n+")) {
            if (tokenEstimator.estimate(paragraph) > bodyTarget) {
                flush(current, parts);
                splitLongParagraph(paragraph, parts, bodyTarget);
                continue;
            }
            if (!current.isEmpty() && tokenEstimator.estimate(join(current, paragraph)) > bodyTarget) {
                flush(current, parts);
            }
            if (!current.isEmpty()) {
                current.append("\n\n");
            }
            current.append(paragraph);
        }
        flush(current, parts);
        if (heading == null) {
            return parts;
        }
        return parts.stream().map(part -> heading + "\n" + part).toList();
    }

    private void splitLongParagraph(final String paragraph, final List<String> parts, final int targetTokens) {
        final String[] sentences = paragraph.split("(?<=[.!?;:])\\s+");
        final StringBuilder current = new StringBuilder();
        for (final String sentence : sentences) {
            if (!current.isEmpty() && tokenEstimator.estimate(join(current, sentence)) > targetTokens) {
                flush(current, parts);
            }
            if (tokenEstimator.estimate(sentence) > targetTokens) {
                splitLongSentence(sentence, parts, targetTokens);
                continue;
            }
            if (!current.isEmpty()) {
                current.append(' ');
            }
            current.append(sentence);
        }
        flush(current, parts);
    }

    private void splitLongSentence(final String sentence, final List<String> parts, final int targetTokens) {
        final String[] words = sentence.split("\\s+");
        final StringBuilder current = new StringBuilder();
        for (final String word : words) {
            if (!current.isEmpty() && tokenEstimator.estimate(join(current, word)) > targetTokens) {
                flush(current, parts);
            }
            if (!current.isEmpty()) {
                current.append(' ');
            }
            current.append(word);
        }
        flush(current, parts);
    }

    private String join(final StringBuilder prefix, final String suffix) {
        return prefix.isEmpty() ? suffix : prefix + "\n\n" + suffix;
    }

    private void flush(final StringBuilder current, final List<String> chunks) {
        final String value = current.toString().strip();
        if (!value.isBlank()) {
            chunks.add(value);
        }
        current.setLength(0);
    }
}
