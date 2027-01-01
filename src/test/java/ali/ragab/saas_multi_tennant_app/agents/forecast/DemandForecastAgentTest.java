package ali.ragab.saas_multi_tennant_app.agents.forecast;

import ali.ragab.saas_multi_tennant_app.agents.common.AgentRunContext;
import ali.ragab.saas_multi_tennant_app.agents.common.AgentType;
import ali.ragab.saas_multi_tennant_app.agents.common.DeterministicLlmGateway;
import ali.ragab.saas_multi_tennant_app.entities.DemandForecast;
import ali.ragab.saas_multi_tennant_app.entities.Product;
import ali.ragab.saas_multi_tennant_app.entities.Vendor;
import ali.ragab.saas_multi_tennant_app.entities.VendorProduct;
import ali.ragab.saas_multi_tennant_app.repositories.DemandForecastRepository;
import ali.ragab.saas_multi_tennant_app.repositories.ProductRepository;
import ali.ragab.saas_multi_tennant_app.repositories.VendorProductRepository;
import ali.ragab.saas_multi_tennant_app.services.AgentRunService;
import jakarta.persistence.EntityNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DemandForecastAgentTest {

    private DemandSeriesBuilder seriesBuilder;
    private ProductRepository productRepository;
    private VendorProductRepository vendorProductRepository;
    private DemandForecastRepository forecastRepository;
    private AgentRunService agentRunService;
    private DemandForecastAgent agent;

    @BeforeEach
    void setUp() {
        seriesBuilder = mock(DemandSeriesBuilder.class);
        productRepository = mock(ProductRepository.class);
        vendorProductRepository = mock(VendorProductRepository.class);
        forecastRepository = mock(DemandForecastRepository.class);
        agentRunService = mock(AgentRunService.class);

        when(agentRunService.startRunContext(eq(AgentType.FORECAST), anyString()))
                .thenReturn(new AgentRunContext("run-1", AgentType.FORECAST, 1));
        when(forecastRepository.save(any(DemandForecast.class))).thenAnswer(inv -> {
            final DemandForecast f = inv.getArgument(0);
            f.setId("fc-" + f.getProduct().getReference());
            return f;
        });

        final PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
        when(txManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());

        agent = new DemandForecastAgent(
                List.of(new MovingAverageForecaster(), new ExponentialSmoothingForecaster(0.3)),
                seriesBuilder,
                new ConfidenceCalculator(),
                new ForecastExplanationService(new DeterministicLlmGateway()),
                productRepository,
                vendorProductRepository,
                forecastRepository,
                agentRunService,
                txManager,
                ForecastMethod.SES,
                28,
                14,
                7,
                7);
    }

    @Test
    @DisplayName("Logs one AgentRunLog step per SKU, resolves vendor lead-time horizon, and completes run")
    void logsOneStepPerSkuAndCompletesRun() {
        final Product p1 = Product.builder().id("p-1").reference("SKU-118").name("Bolt").build();
        final Product p2 = Product.builder().id("p-2").reference("SKU-204").name("Nut").build();
        when(productRepository.findNonDeletedIdsAfter(null, 100)).thenReturn(List.of("p-1", "p-2"));
        when(productRepository.findAllById(List.of("p-1", "p-2"))).thenReturn(List.of(p1, p2));
        when(vendorProductRepository.findActiveByProductId("p-1"))
                .thenReturn(List.of(VendorProduct.builder().leadTimeDays(5).build()));
        when(vendorProductRepository.findActiveByProductId("p-2")).thenReturn(List.of());
        when(seriesBuilder.build(anyString(), eq(28), any(LocalDate.class)))
                .thenReturn(new DemandSeriesBuilder.DemandSeries(
                        LocalDate.now().minusDays(27), LocalDate.now(),
                        Collections.nCopies(28, 3.0), 28, 28));

        final DemandForecastAgent.RunOutcome outcome = agent.runForecast(null, null, null, "MANUAL_API");

        assertEquals(2, outcome.forecasts().size());
        assertEquals(12, outcome.forecasts().get(0).getHorizonDays()); // 5 + 7
        assertEquals(14, outcome.forecasts().get(1).getHorizonDays()); // default 7 + 7
        verify(agentRunService, times(2)).logStep(any(AgentRunContext.class), anyString(), any(), any(), eq("COMPLETED"), isNull(), isNull());
        verify(agentRunService).completeRun(eq("run-1"), anyString());
    }

    @Test
    @DisplayName("Marks AgentRun FAILED when target product is missing")
    void failsRunWhenProductNotFound() {
        when(productRepository.findByIdAndDeletedFalse("missing")).thenReturn(Optional.empty());

        assertThrows(EntityNotFoundException.class,
                () -> agent.runForecast("missing", null, null, "MANUAL_API"));
        verify(agentRunService).failRun(eq("run-1"), anyString());
    }

    @Test
    @DisplayName("Deterministically selects VendorProduct leadTimeDays by id regardless of repository order")
    void deterministicVendorLeadTimeSelectionAndFallbacks() {
        final Product p1 = Product.builder().id("p-1").reference("SKU-118").name("Bolt").build();
        final Product p2 = Product.builder().id("p-2").reference("SKU-204").name("Nut").build();
        final Product p3 = Product.builder().id("p-3").reference("SKU-305").name("Valve").build();
        when(productRepository.findNonDeletedIdsAfter(null, 100)).thenReturn(List.of("p-1", "p-2", "p-3"));
        when(productRepository.findAllById(List.of("p-1", "p-2", "p-3"))).thenReturn(List.of(p1, p2, p3));

        final VendorProduct vpB = VendorProduct.builder().id("vp-b").leadTimeDays(9).build();
        final VendorProduct vpA = VendorProduct.builder()
                .id("vp-a").leadTimeDays(null)
                .vendor(Vendor.builder().defaultLeadTimeDays(12).build())
                .build();
        // Order reversed (vpB before vpA), vpB still wins because explicit VendorProduct.leadTimeDays takes priority.
        when(vendorProductRepository.findActiveByProductId("p-1")).thenReturn(List.of(vpA, vpB));
        // Only vendor defaultLeadTimeDays available (12 + 7 = 19).
        when(vendorProductRepository.findActiveByProductId("p-2")).thenReturn(List.of(vpA));
        // Both null => app default leadTimeDays (7 + 7 = 14).
        when(vendorProductRepository.findActiveByProductId("p-3")).thenReturn(List.of(
                VendorProduct.builder().id("vp-c").leadTimeDays(null)
                        .vendor(Vendor.builder().defaultLeadTimeDays(null).build()).build()));

        when(seriesBuilder.build(anyString(), eq(28), any(LocalDate.class)))
                .thenReturn(new DemandSeriesBuilder.DemandSeries(
                        LocalDate.now().minusDays(27), LocalDate.now(),
                        Collections.nCopies(28, 3.0), 28, 28));

        final DemandForecastAgent.RunOutcome first = agent.runForecast(null, null, null, "MANUAL_API");
        assertEquals(16, first.forecasts().get(0).getHorizonDays()); // 9 + 7
        assertEquals(19, first.forecasts().get(1).getHorizonDays()); // 12 + 7
        assertEquals(14, first.forecasts().get(2).getHorizonDays()); // 7 + 7

        // Flip input order and verify identical result.
        when(vendorProductRepository.findActiveByProductId("p-1")).thenReturn(List.of(vpB, vpA));
        final DemandForecastAgent.RunOutcome second = agent.runForecast(null, null, null, "MANUAL_API");
        assertEquals(16, second.forecasts().get(0).getHorizonDays());
    }

    @Test
    @DisplayName("Logs FAILED for a failing SKU, continues batch, and does not log COMPLETED for failed SKU")
    void isolatesSingleSkuFailureInBatch() {
        final Product p1 = Product.builder().id("p-1").reference("SKU-118").name("Bolt").build();
        final Product p2 = Product.builder().id("p-2").reference("SKU-204").name("Nut").build();
        when(productRepository.findNonDeletedIdsAfter(null, 100)).thenReturn(List.of("p-1", "p-2"));
        when(productRepository.findAllById(List.of("p-1", "p-2"))).thenReturn(List.of(p1, p2));
        when(vendorProductRepository.findActiveByProductId(anyString())).thenReturn(List.of());
        when(seriesBuilder.build(eq("p-1"), eq(28), any(LocalDate.class)))
                .thenThrow(new RuntimeException("DB error on SKU-118"));
        when(seriesBuilder.build(eq("p-2"), eq(28), any(LocalDate.class)))
                .thenReturn(new DemandSeriesBuilder.DemandSeries(
                        LocalDate.now().minusDays(27), LocalDate.now(),
                        Collections.nCopies(28, 3.0), 28, 28));

        final DemandForecastAgent.RunOutcome outcome = agent.runForecast(null, null, null, "SCHEDULED_NIGHTLY");

        assertEquals(1, outcome.forecasts().size());
        assertEquals("SKU-204", outcome.forecasts().getFirst().getProduct().getReference());
        verify(agentRunService).logStep(any(AgentRunContext.class), eq("FORECAST_SKU-118"), any(), isNull(), eq("FAILED"), anyString(), isNull());
        verify(agentRunService).logStep(any(AgentRunContext.class), eq("FORECAST_SKU-204"), any(), any(), eq("COMPLETED"), isNull(), isNull());
        verify(agentRunService).completeRun(eq("run-1"), anyString());
    }

    @Test
    @DisplayName("Marks AgentRun FAILED when all SKUs in a batch fail")
    void failsRunWhenAllSkusFail() {
        final Product p1 = Product.builder().id("p-1").reference("SKU-118").name("Bolt").build();
        when(productRepository.findNonDeletedIdsAfter(null, 100)).thenReturn(List.of("p-1"));
        when(productRepository.findAllById(List.of("p-1"))).thenReturn(List.of(p1));
        when(vendorProductRepository.findActiveByProductId(anyString())).thenReturn(List.of());
        when(seriesBuilder.build(eq("p-1"), eq(28), any(LocalDate.class)))
                .thenThrow(new RuntimeException("DB failure"));

        final DemandForecastAgent.RunOutcome outcome = agent.runForecast(null, null, null, "SCHEDULED_NIGHTLY");

        assertEquals(0, outcome.forecasts().size());
        verify(agentRunService).logStep(any(AgentRunContext.class), eq("FORECAST_SKU-118"), any(), isNull(), eq("FAILED"), anyString(), isNull());
        verify(agentRunService).failRun(eq("run-1"), anyString());
    }

    @Test
    @DisplayName("Post-commit COMPLETED audit failure does not mark committed forecast FAILED or abort remaining SKUs")
    void postCommitAuditFailureDoesNotAbortBatchOrLogFailedStep() {
        final Product p1 = Product.builder().id("p-1").reference("SKU-118").name("Bolt").build();
        final Product p2 = Product.builder().id("p-2").reference("SKU-204").name("Nut").build();
        when(productRepository.findNonDeletedIdsAfter(null, 100)).thenReturn(List.of("p-1", "p-2"));
        when(productRepository.findAllById(List.of("p-1", "p-2"))).thenReturn(List.of(p1, p2));
        when(vendorProductRepository.findActiveByProductId(anyString())).thenReturn(List.of());
        when(seriesBuilder.build(anyString(), eq(28), any(LocalDate.class)))
                .thenReturn(new DemandSeriesBuilder.DemandSeries(
                        LocalDate.now().minusDays(27), LocalDate.now(),
                        Collections.nCopies(28, 3.0), 28, 28));
        when(agentRunService.logStep(any(AgentRunContext.class), eq("FORECAST_SKU-118"), any(), any(), eq("COMPLETED"), isNull(), isNull()))
                .thenThrow(new RuntimeException("audit DB hiccup"));

        final DemandForecastAgent.RunOutcome outcome = agent.runForecast(null, null, null, "SCHEDULED_NIGHTLY");

        assertEquals(2, outcome.forecasts().size());
        verify(agentRunService, times(0)).logStep(any(AgentRunContext.class), eq("FORECAST_SKU-118"), any(), any(), eq("FAILED"), any(), any());
        verify(agentRunService).logStep(any(AgentRunContext.class), eq("FORECAST_SKU-204"), any(), any(), eq("COMPLETED"), isNull(), isNull());
        verify(agentRunService).completeRun(eq("run-1"), eq("Generated 2 forecast(s) (1 audit log warning(s)) using SES (window=28d)"));
    }
}
