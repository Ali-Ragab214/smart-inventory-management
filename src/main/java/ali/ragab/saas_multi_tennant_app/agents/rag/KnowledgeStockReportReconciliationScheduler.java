package ali.ragab.saas_multi_tennant_app.agents.rag;

import ali.ragab.saas_multi_tennant_app.config.TenantContext;
import ali.ragab.saas_multi_tennant_app.config.TenantSchemaName;
import ali.ragab.saas_multi_tennant_app.config.TenantSchemaResolver;
import ali.ragab.saas_multi_tennant_app.repositories.KnowledgeDocumentRepository;
import ali.ragab.saas_multi_tennant_app.repositories.KnowledgeDocumentRepository.KnowledgeDocumentSourceRefRow;
import ali.ragab.saas_multi_tennant_app.repositories.ProductRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/** Daily reconciliation is the recovery path for lost in-memory stock-report events. */
@Component
@RequiredArgsConstructor
@Slf4j
public class KnowledgeStockReportReconciliationScheduler {

    private static final int BATCH_SIZE = 100;

    private final TenantSchemaResolver tenantSchemaResolver;
    private final ProductRepository productRepository;
    private final KnowledgeDocumentRepository knowledgeDocumentRepository;
    private final KnowledgeBusinessEventListener eventListener;
    private final AtomicBoolean running = new AtomicBoolean();

    @Scheduled(cron = "0 15 2 * * *", zone = "UTC")
    public void reconcileDaily() {
        if (!running.compareAndSet(false, true)) {
            log.info("Skipping stock report reconciliation because the previous run is still active");
            return;
        }
        try {
            reconcileTenants();
        } catch (final RuntimeException failure) {
            log.error("Stock report reconciliation failed before all tenants were enumerated", failure);
        } finally {
            running.set(false);
        }
    }

    private void reconcileTenants() {
        String afterTenantId = null;
        List<String> tenantIds;
        do {
            tenantIds = tenantSchemaResolver.findActiveTenantIdsAfter(afterTenantId, BATCH_SIZE);
            for (final String tenantId : tenantIds) {
                try {
                    reconcileTenant(tenantId);
                } catch (final RuntimeException failure) {
                    log.error("Stock report reconciliation failed for tenant {}", tenantId, failure);
                }
            }
            if (!tenantIds.isEmpty()) {
                afterTenantId = tenantIds.getLast();
            }
        } while (tenantIds.size() == BATCH_SIZE);
    }

    private void reconcileTenant(final String tenantId) {
        final String previousTenant = TenantContext.getCurrentTenant();
        final String previousSchema = TenantContext.getCurrentSchema();
        try {
            final String schema = TenantSchemaName.validateTenantSchema(
                    tenantSchemaResolver.resolveTenantSchema(tenantId));
            TenantContext.setCurrentTenant(tenantId);
            TenantContext.setCurrentSchema(schema);

            final StockReportPeriod period = StockReportPeriod.currentUtcWeek();
            String afterProductId = null;
            List<String> productIds;
            do {
                productIds = productRepository.findNonDeletedIdsAfter(afterProductId, BATCH_SIZE);
                for (final String productId : productIds) {
                    // The listener catches/logs each product failure so later products still run.
                    eventListener.refreshStockReportForCurrentTenant(productId, period);
                }
                if (!productIds.isEmpty()) {
                    afterProductId = productIds.getLast();
                }
            } while (productIds.size() == BATCH_SIZE);

            reconcileDeletedCurrentWeekReports(period);
        } finally {
            restoreTenantContext(previousTenant, previousSchema);
        }
    }

    private void reconcileDeletedCurrentWeekReports(final StockReportPeriod period) {
        final String periodSuffix = ":" + period.key();
        String afterDocumentId = null;
        List<KnowledgeDocumentSourceRefRow> orphanedRows;
        do {
            orphanedRows = knowledgeDocumentRepository.findOrphanedStockReportRowsAfter(
                    periodSuffix, afterDocumentId, BATCH_SIZE);
            for (final KnowledgeDocumentSourceRefRow row : orphanedRows) {
                try {
                    eventListener.reconcileDeletedStockReportForCurrentTenant(row.getSourceRefId(), period);
                } catch (final RuntimeException failure) {
                    log.error("Stock report deletion reconciliation failed for tenant {} document {}",
                            TenantContext.requireTenant(), row.getId(), failure);
                }
            }
            if (!orphanedRows.isEmpty()) {
                afterDocumentId = orphanedRows.getLast().getId();
            }
        } while (orphanedRows.size() == BATCH_SIZE);
    }

    private void restoreTenantContext(final String tenantId, final String schema) {
        if (tenantId == null && schema == null) {
            TenantContext.clearCurrentTenant();
        } else {
            TenantContext.setCurrentTenant(tenantId);
            TenantContext.setCurrentSchema(schema);
        }
    }
}
