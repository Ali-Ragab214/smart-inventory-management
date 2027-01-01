package ali.ragab.saas_multi_tennant_app.agents.forecast;

import ali.ragab.saas_multi_tennant_app.agents.common.TenantJobRunner;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicBoolean;

@Component
@ConditionalOnProperty(name = "app.forecast.scheduler.enabled", havingValue = "true", matchIfMissing = true)
@RequiredArgsConstructor
@Slf4j
public class DemandForecastScheduler {

    private final TenantJobRunner tenantJobRunner;
    private final DemandForecastAgent demandForecastAgent;
    private final AtomicBoolean running = new AtomicBoolean();

    @Scheduled(cron = "${app.forecast.cron:0 0 2 * * *}", zone = "UTC")
    public void runNightlyForecasts() {
        if (!running.compareAndSet(false, true)) {
            log.info("Skipping nightly demand forecast because the previous run is still active");
            return;
        }
        try {
            final TenantJobRunner.JobRunSummary summary = tenantJobRunner.runForAllActiveTenants(
                    "demand-forecast-nightly",
                    tenantId -> demandForecastAgent.runForecast(null, null, null, "SCHEDULED_NIGHTLY"));
            log.info("Nightly demand forecast finished: succeeded={}, failed={}",
                    summary.succeeded(), summary.failed());
        } finally {
            running.set(false);
        }
    }
}
