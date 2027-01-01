package ali.ragab.saas_multi_tennant_app.services;

import ali.ragab.saas_multi_tennant_app.agents.forecast.DemandForecastAgent;
import ali.ragab.saas_multi_tennant_app.common.PageResponse;
import ali.ragab.saas_multi_tennant_app.entities.DemandForecast;
import ali.ragab.saas_multi_tennant_app.exceptions.InvalidRequestException;
import ali.ragab.saas_multi_tennant_app.exceptions.ResourceNotFoundException;
import ali.ragab.saas_multi_tennant_app.repositories.DemandForecastRepository;
import ali.ragab.saas_multi_tennant_app.repositories.ProductRepository;
import ali.ragab.saas_multi_tennant_app.requests.ForecastRunRequest;
import ali.ragab.saas_multi_tennant_app.responses.ForecastResponse;
import ali.ragab.saas_multi_tennant_app.responses.ForecastRunSummaryResponse;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class DemandForecastService {

    private static final int MAX_HISTORY_LIMIT = 100;
    private static final int DEFAULT_HISTORY_LIMIT = 20;

    private final DemandForecastAgent demandForecastAgent;
    private final DemandForecastRepository demandForecastRepository;
    private final ProductRepository productRepository;

    public ForecastRunSummaryResponse runForecast(final ForecastRunRequest request) {
        final String productId = request == null ? null : request.getProductId();
        final Integer windowDays = request == null ? null : request.getWindowDays();
        final Integer horizonDays = request == null ? null : request.getHorizonDays();

        final DemandForecastAgent.RunOutcome outcome =
                demandForecastAgent.runForecast(productId, windowDays, horizonDays, "MANUAL_API");

        final List<ForecastResponse> responses = outcome.forecasts().stream()
                .map(this::toResponse)
                .toList();

        return ForecastRunSummaryResponse.builder()
                .runId(outcome.runId())
                .method(outcome.method())
                .windowDays(outcome.windowDays())
                .forecastsGenerated(responses.size())
                .forecasts(responses)
                .build();
    }

    @Transactional(readOnly = true)
    public PageResponse<ForecastResponse> findAll(
            final String productId,
            final boolean latest,
            final int page,
            final int size) {
        if (page < 0) {
            throw new InvalidRequestException("Page index must not be negative");
        }
        if (size < 1 || size > 100) {
            throw new InvalidRequestException("Page size must be between 1 and 100");
        }
        final String normalizedProductId = productId == null || productId.isBlank() ? null : productId.trim();
        final Page<DemandForecast> result = latest
                ? demandForecastRepository.findLatestPerProduct(normalizedProductId, PageRequest.of(page, size))
                : demandForecastRepository.findAllFiltered(normalizedProductId, PageRequest.of(page, size));

        return PageResponse.of(result.map(this::toResponse));
    }

    @Transactional(readOnly = true)
    public ForecastResponse findLatestByProductId(final String productId) {
        requireActiveProduct(productId);
        final DemandForecast forecast = demandForecastRepository.findLatestByProductId(productId)
                .orElseThrow(() -> new ResourceNotFoundException("No forecast found for product " + productId));
        return toResponse(forecast);
    }

    @Transactional(readOnly = true)
    public List<ForecastResponse> findHistoryByProductId(final String productId, final Integer limit) {
        requireActiveProduct(productId);
        final int effectiveLimit = limit == null ? DEFAULT_HISTORY_LIMIT : Math.min(Math.max(1, limit), MAX_HISTORY_LIMIT);
        return demandForecastRepository
                .findByProductIdOrderByGeneratedAtDesc(productId, PageRequest.of(0, effectiveLimit))
                .stream()
                .map(this::toResponse)
                .toList();
    }

    private void requireActiveProduct(final String productId) {
        if (productId == null || productId.isBlank()) {
            throw new InvalidRequestException("Product id is required");
        }
        productRepository.findByIdAndDeletedFalse(productId.trim())
                .orElseThrow(() -> new EntityNotFoundException("Product not found: " + productId));
    }

    private ForecastResponse toResponse(final DemandForecast forecast) {
        return ForecastResponse.builder()
                .id(forecast.getId())
                .productId(forecast.getProduct().getId())
                .sku(forecast.getProduct().getReference())
                .productName(forecast.getProduct().getName())
                .generatedAt(forecast.getGeneratedAt())
                .method(forecast.getMethod())
                .windowDays(forecast.getWindowDays())
                .horizonDays(forecast.getHorizonDays())
                .dailyRate(forecast.getDailyRate())
                .predictedDemand(forecast.getPredictedDemand())
                .confidence(forecast.getConfidence())
                .trendPct(forecast.getTrendPct())
                .explanation(forecast.getExplanation())
                .explanationSource(forecast.getExplanationSource())
                .modelVersion(forecast.getModelVersion())
                .runId(forecast.getRunId())
                .build();
    }
}
