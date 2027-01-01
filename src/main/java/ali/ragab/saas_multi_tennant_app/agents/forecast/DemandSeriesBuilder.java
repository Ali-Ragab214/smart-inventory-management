package ali.ragab.saas_multi_tennant_app.agents.forecast;

import ali.ragab.saas_multi_tennant_app.repositories.StockMvtRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class DemandSeriesBuilder {

    private final StockMvtRepository stockMvtRepository;

    public DemandSeries build(final String productId, final int windowDays, final LocalDate endDate) {
        if (windowDays < 1) {
            throw new IllegalArgumentException("windowDays must be at least 1");
        }
        final LocalDate startDate = endDate.minusDays(windowDays - 1L);
        final List<StockMvtRepository.DailyDemandRow> rows =
                stockMvtRepository.aggregateDailySales(productId, startDate, endDate);
        return fromRows(startDate, endDate, rows);
    }

    public DemandSeries fromRows(
            final LocalDate startDate,
            final LocalDate endDate,
            final List<StockMvtRepository.DailyDemandRow> rows) {
        final Map<LocalDate, Double> byDate = new HashMap<>();
        for (final StockMvtRepository.DailyDemandRow row : rows) {
            if (row == null || row.getMovementDate() == null || row.getTotalQuantity() == null) {
                continue;
            }
            byDate.merge(row.getMovementDate(), row.getTotalQuantity().doubleValue(), Double::sum);
        }

        final List<Double> values = new ArrayList<>();
        int nonZeroDays = 0;
        LocalDate earliestSaleDate = null;
        for (LocalDate d = startDate; !d.isAfter(endDate); d = d.plusDays(1)) {
            final double qty = Math.max(0.0, byDate.getOrDefault(d, 0.0));
            values.add(qty);
            if (qty > 0.0) {
                nonZeroDays++;
                if (earliestSaleDate == null) {
                    earliestSaleDate = d;
                }
            }
        }

        final int observedHistoryDays = earliestSaleDate == null
                ? 0
                : (int) (endDate.toEpochDay() - earliestSaleDate.toEpochDay() + 1);
        return new DemandSeries(startDate, endDate, values, observedHistoryDays, nonZeroDays);
    }

    public record DemandSeries(
            LocalDate startDate,
            LocalDate endDate,
            List<Double> dailyValues,
            int observedHistoryDays,
            int nonZeroSaleDays
    ) {
        public int windowDays() {
            return dailyValues.size();
        }
    }
}
