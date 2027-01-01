package ali.ragab.saas_multi_tennant_app.agents.forecast;

import ali.ragab.saas_multi_tennant_app.repositories.StockMvtRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;

class ForecastingEngineTest {

    private static final double EPS = 1e-6;

    private final MovingAverageForecaster ma = new MovingAverageForecaster();
    private final ExponentialSmoothingForecaster ses = new ExponentialSmoothingForecaster(0.3);
    private final ConfidenceCalculator calculator = new ConfidenceCalculator();
    private final DemandSeriesBuilder seriesBuilder = new DemandSeriesBuilder(mock(StockMvtRepository.class));

    @Test
    @DisplayName("Moving Average computes exact mean over known daily series")
    void movingAverageKnownSeries() {
        final List<Double> series = List.of(2.0, 4.0, 6.0, 8.0);
        assertEquals(5.0, ma.forecastDailyRate(series), EPS);
        assertEquals(ForecastMethod.MOVING_AVERAGE, ma.method());
    }

    @Test
    @DisplayName("SES computes exact smoothed level with level_0 = y_0 and alpha = 0.3")
    void sesKnownSeries() {
        // level_0 = 10.0
        // level_1 = 0.3 * 20.0 + 0.7 * 10.0 = 13.0
        // level_2 = 0.3 * 30.0 + 0.7 * 13.0 = 18.1
        final List<Double> series = List.of(10.0, 20.0, 30.0);
        assertEquals(18.1, ses.forecastDailyRate(series), EPS);
        assertEquals(ForecastMethod.SES, ses.method());
    }

    @Test
    @DisplayName("Empty and zero-only series return zero daily rate and LOW confidence")
    void emptyAndZeroSeries() {
        assertEquals(0.0, ma.forecastDailyRate(List.of()), EPS);
        assertEquals(0.0, ses.forecastDailyRate(List.of()), EPS);
        assertEquals(ForecastConfidence.LOW, calculator.calculateConfidence(List.of(), 0, 14));
        assertEquals(ForecastConfidence.LOW, calculator.calculateConfidence(Collections.nCopies(28, 0.0), 0, 14));
    }

    @Test
    @DisplayName("Trend calculation guards against zero previous 7-day average and computes exact % otherwise")
    void trendCalculationAndZeroDenominator() {
        final List<Double> zeroPrev = List.of(
                0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0,
                5.0, 5.0, 5.0, 5.0, 5.0, 5.0, 5.0);
        assertEquals(new BigDecimal("0.00"), calculator.calculateTrendPct(zeroPrev));

        final List<Double> increasing = List.of(
                10.0, 10.0, 10.0, 10.0, 10.0, 10.0, 10.0,
                15.0, 15.0, 15.0, 15.0, 15.0, 15.0, 15.0);
        assertEquals(new BigDecimal("50.00"), calculator.calculateTrendPct(increasing));

        assertEquals(new BigDecimal("0.00"), calculator.calculateTrendPct(List.of(1.0, 2.0, 3.0)));
    }

    @Test
    @DisplayName("Confidence thresholds distinguish HIGH, MEDIUM, and LOW")
    void confidenceBoundaries() {
        final List<Double> steady21 = Collections.nCopies(21, 10.0); // CV = 0.0 <= 0.5
        assertEquals(ForecastConfidence.HIGH, calculator.calculateConfidence(steady21, 21, 14));

        final List<Double> steady14 = Collections.nCopies(14, 10.0); // 14 <= days < 21 => MEDIUM
        assertEquals(ForecastConfidence.MEDIUM, calculator.calculateConfidence(steady14, 14, 14));

        // 13 observed days => LOW
        assertEquals(ForecastConfidence.LOW, calculator.calculateConfidence(steady14, 13, 14));

        // 28-day calendar window with 7 leading zeros + 21 steady days => CV over observed 21 days is 0.0 => HIGH
        final List<Double> leadingZeros28 = new java.util.ArrayList<>(Collections.nCopies(7, 0.0));
        leadingZeros28.addAll(Collections.nCopies(21, 5.0));
        assertEquals(ForecastConfidence.HIGH, calculator.calculateConfidence(leadingZeros28, 21, 14));

        // 21 observed days with internal zero-demand days (spiky) => internal zeros remain included in CV => LOW
        final List<Double> internalZeros21 = List.of(
                10.0, 0.0, 20.0, 0.0, 20.0, 0.0, 20.0,
                0.0, 20.0, 0.0, 20.0, 0.0, 20.0, 0.0,
                20.0, 0.0, 20.0, 0.0, 20.0, 0.0, 20.0);
        assertEquals(ForecastConfidence.LOW, calculator.calculateConfidence(internalZeros21, 21, 14));

        // 21 days with high variance (CV = 1.0 > 0.8) => LOW
        final List<Double> spiky = List.of(
                0.0, 20.0, 0.0, 20.0, 0.0, 20.0, 0.0,
                20.0, 0.0, 20.0, 0.0, 20.0, 0.0, 20.0,
                0.0, 20.0, 0.0, 20.0, 0.0, 20.0, 10.0);
        assertEquals(ForecastConfidence.LOW, calculator.calculateConfidence(spiky, 21, 14));
    }

    @Test
    @DisplayName("DemandSeriesBuilder zero-fills missing dates and counts observed history from earliest sale")
    void zeroFillsMissingDates() {
        final LocalDate start = LocalDate.of(2026, 12, 1);
        final LocalDate end = LocalDate.of(2026, 12, 5);
        final List<StockMvtRepository.DailyDemandRow> rows = List.of(
                row(LocalDate.of(2026, 12, 2), 4L),
                row(LocalDate.of(2026, 12, 5), 6L));

        final DemandSeriesBuilder.DemandSeries series = seriesBuilder.fromRows(start, end, rows);

        assertEquals(List.of(0.0, 4.0, 0.0, 0.0, 6.0), series.dailyValues());
        assertEquals(4, series.observedHistoryDays());
        assertEquals(2, series.nonZeroSaleDays());
    }

    private StockMvtRepository.DailyDemandRow row(final LocalDate date, final Long qty) {
        return new StockMvtRepository.DailyDemandRow() {
            @Override
            public LocalDate getMovementDate() {
                return date;
            }

            @Override
            public Long getTotalQuantity() {
                return qty;
            }
        };
    }
}
