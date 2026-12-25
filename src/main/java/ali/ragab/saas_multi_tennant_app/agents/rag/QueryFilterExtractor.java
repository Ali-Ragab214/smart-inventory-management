package ali.ragab.saas_multi_tennant_app.agents.rag;

import ali.ragab.saas_multi_tennant_app.repositories.VendorRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

//extract search details from user question
@Component
@RequiredArgsConstructor
public class QueryFilterExtractor {

    private static final Pattern SKU_PATTERN = Pattern.compile("\\b(SKU-\\d+)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern PRICE_INTENT_PATTERN = Pattern.compile(
            "\\b(last\\s+paid|last\\s+pay|last\\s+price|previous\\s+price|paid\\s+for|unit\\s+price|purchase\\s+price|price\\s+history|cost\\s+of|how\\s+much\\s+did\\s+we\\s+pay)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern CONTRACT_HINT_PATTERN = Pattern.compile(
            "\\b(contract|agreement|msa|clause|terms|rebate|discount\\s+tier|sla|penalty)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern CATALOG_HINT_PATTERN = Pattern.compile(
            "\\b(catalog|catalogue|list\\s+price|moq|minimum\\s+order|lead\\s+time)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern STOCK_HINT_PATTERN = Pattern.compile(
            "\\b(stock\\s+report|inventory\\s+report|on\\s+hand|movement\\s+summary)\\b",
            Pattern.CASE_INSENSITIVE);

    private final VendorRepository vendorRepository;

    public ExtractedFilters extract(
            final String question,
            final String explicitVendorId,
            final String explicitSku,
            final KnowledgeSourceType explicitSourceType) {
        final String text = question == null ? "" : question.trim();

        final String sku = normalizeNonBlank(explicitSku) != null
                ? explicitSku.trim().toUpperCase(Locale.ROOT)
                : extractSku(text);

        final String vendorId = normalizeNonBlank(explicitVendorId) != null
                ? explicitVendorId.trim()
                : extractVendorId(text);

        final boolean priceIntent = PRICE_INTENT_PATTERN.matcher(text).find();

        final KnowledgeSourceType sourceType = explicitSourceType != null
                ? explicitSourceType
                : extractSourceTypeHint(text, priceIntent);

        return new ExtractedFilters(vendorId, sku, sourceType, priceIntent);
    }

    private String extractSku(final String text) {
        final Matcher matcher = SKU_PATTERN.matcher(text);
        if (matcher.find()) {
            return matcher.group(1).toUpperCase(Locale.ROOT);
        }
        return null;
    }

    private String extractVendorId(final String text) {
        if (text.isEmpty()) {
            return null;
        }
        final String lowerQuestion = text.toLowerCase(Locale.ROOT);
        final List<VendorRepository.VendorNameRow> vendors = vendorRepository.findActiveVendorNames();
        return vendors.stream()
                .filter(v -> v.getName() != null && !v.getName().isBlank())
                .sorted(Comparator.comparingInt((VendorRepository.VendorNameRow v) -> v.getName().length()).reversed())
                .filter(v -> containsWholePhrase(lowerQuestion, v.getName().trim().toLowerCase(Locale.ROOT)))
                .map(VendorRepository.VendorNameRow::getId)
                .findFirst()
                .orElse(null);
    }

    private boolean containsWholePhrase(final String lowerText, final String lowerPhrase) {
        final Pattern pattern = Pattern.compile("(?<!\\w)" + Pattern.quote(lowerPhrase) + "(?!\\w)");
        return pattern.matcher(lowerText).find();
    }

    private KnowledgeSourceType extractSourceTypeHint(final String text, final boolean priceIntent) {
        if (priceIntent) {
            return KnowledgeSourceType.PURCHASE_ORDER_PRICE;
        }
        if (CONTRACT_HINT_PATTERN.matcher(text).find()) {
            return KnowledgeSourceType.CONTRACT;
        }
        if (CATALOG_HINT_PATTERN.matcher(text).find()) {
            return KnowledgeSourceType.VENDOR_CATALOG;
        }
        if (STOCK_HINT_PATTERN.matcher(text).find()) {
            return KnowledgeSourceType.STOCK_REPORT;
        }
        return null;
    }

    private String normalizeNonBlank(final String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    public record ExtractedFilters(
            String vendorId,
            String sku,
            KnowledgeSourceType sourceType,
            boolean priceIntent
    ) {
    }
}
