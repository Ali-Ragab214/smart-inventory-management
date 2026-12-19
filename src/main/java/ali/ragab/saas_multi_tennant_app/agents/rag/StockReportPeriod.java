package ali.ragab.saas_multi_tennant_app.agents.rag;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;
import java.time.DayOfWeek;
import java.time.temporal.WeekFields;
import java.util.Locale;

/** Stable UTC ISO-week identity for a current-position stock snapshot. */
public record StockReportPeriod(LocalDate weekStart, String key) {

    private static final WeekFields ISO = WeekFields.ISO;

    public StockReportPeriod {
        if (weekStart == null || weekStart.getDayOfWeek() != DayOfWeek.MONDAY
                || key == null || !key.equals(keyFor(weekStart))) {
            throw new IllegalArgumentException("Stock report period must be a matching ISO week Monday and key");
        }
    }

    public static StockReportPeriod currentUtcWeek() {
        return at(Instant.now());
    }

    public static StockReportPeriod at(final Instant instant) {
        final LocalDate utcDate = instant.atZone(ZoneOffset.UTC).toLocalDate();
        final LocalDate monday = utcDate.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        return new StockReportPeriod(monday, keyFor(monday));
    }

    public static StockReportPeriod fromKey(final String key) {
        final LocalDate monday = LocalDate.parse(key + "-1", DateTimeFormatter.ISO_WEEK_DATE);
        return new StockReportPeriod(monday, keyFor(monday));
    }

    public String sourceReference(final String productId) {
        if (productId == null || productId.isBlank() || productId.contains(":")) {
            throw new IllegalArgumentException("Product id is invalid for a stock report source reference");
        }
        return productId + ":" + key;
    }

    private static String keyFor(final LocalDate date) {
        return String.format(Locale.ROOT, "%04d-W%02d",
                date.get(ISO.weekBasedYear()), date.get(ISO.weekOfWeekBasedYear()));
    }
}
