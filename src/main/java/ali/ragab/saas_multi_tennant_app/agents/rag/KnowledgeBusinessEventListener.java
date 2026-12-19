package ali.ragab.saas_multi_tennant_app.agents.rag;

import ali.ragab.saas_multi_tennant_app.config.TenantContext;
import ali.ragab.saas_multi_tennant_app.config.TenantSchemaName;
import ali.ragab.saas_multi_tennant_app.config.TenantSchemaResolver;
import ali.ragab.saas_multi_tennant_app.events.KnowledgeProductChangedEvent;
import ali.ragab.saas_multi_tennant_app.events.KnowledgePurchaseOrderFinalizedEvent;
import ali.ragab.saas_multi_tennant_app.events.KnowledgeStockReportChangedEvent;
import ali.ragab.saas_multi_tennant_app.events.KnowledgeVendorCatalogChangedEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Dispatches in-memory AFTER_COMMIT events through a bounded executor. This is
 * best-effort delivery: a process crash can lose queued work because there is
 * no durable outbox or broker.
 */
@Component
@Slf4j
public class KnowledgeBusinessEventListener {

    private final TenantSchemaResolver tenantSchemaResolver;
    private final KnowledgeSourceSnapshotService snapshotService;
    private final KnowledgeSourceDocumentLifecycleService documentLifecycle;
    private final KnowledgeIngestionService ingestionService;
    private final KnowledgeSourceEventLookupService eventLookupService;
    private final TaskExecutor knowledgeIngestionExecutor;

    public KnowledgeBusinessEventListener(
            final TenantSchemaResolver tenantSchemaResolver,
            final KnowledgeSourceSnapshotService snapshotService,
            final KnowledgeSourceDocumentLifecycleService documentLifecycle,
            final KnowledgeIngestionService ingestionService,
            final KnowledgeSourceEventLookupService eventLookupService,
            @Qualifier("knowledgeIngestionExecutor") final TaskExecutor knowledgeIngestionExecutor) {
        this.tenantSchemaResolver = tenantSchemaResolver;
        this.snapshotService = snapshotService;
        this.documentLifecycle = documentLifecycle;
        this.ingestionService = ingestionService;
        this.eventLookupService = eventLookupService;
        this.knowledgeIngestionExecutor = knowledgeIngestionExecutor;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = false)
    public void onVendorChanged(final KnowledgeVendorCatalogChangedEvent event) {
        dispatch(event.tenantId(), "vendor", event.vendorId(), () -> {
            processVendor(event.vendorId());
            eventLookupService.finalizedPurchaseOrdersForVendor(event.vendorId()).forEach(this::processPurchaseOrder);
        });
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = false)
    public void onProductChanged(final KnowledgeProductChangedEvent event) {
        dispatch(event.tenantId(), "product", event.productId(), () -> {
            eventLookupService.vendorIdsForProduct(event.productId()).stream().distinct().sorted()
                    .forEach(this::processVendor);
            eventLookupService.finalizedPurchaseOrdersForProduct(event.productId()).stream().distinct().sorted()
                    .forEach(this::processPurchaseOrder);
            processStockReport(event.productId());
        });
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = false)
    public void onStockReportChanged(final KnowledgeStockReportChangedEvent event) {
        dispatch(event.tenantId(), "stock-report", event.productId(), () -> processStockReport(event.productId()));
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = false)
    public void onPurchaseOrderFinalized(final KnowledgePurchaseOrderFinalizedEvent event) {
        dispatch(event.tenantId(), "purchase-order", event.purchaseOrderId(),
                () -> processPurchaseOrder(event.purchaseOrderId()));
    }

    private void dispatch(final String tenantId, final String sourceKind, final String sourceId, final Runnable work) {
        try {
            knowledgeIngestionExecutor.execute(() -> inTenant(tenantId, sourceKind, sourceId, work));
        } catch (final RuntimeException failure) {
            log.error("Unable to schedule post-commit knowledge processing for tenant {} {} {}",
                    tenantId, sourceKind, sourceId, failure);
        }
    }

    private void processVendor(final String vendorId) {
        try {
            final KnowledgeSourceSnapshot snapshot = loadVendorSnapshot(vendorId);
            if (snapshot.chunks().isEmpty()) {
                documentLifecycle.softDeleteIfSnapshotCurrent(snapshot);
                return;
            }
            final String documentId = documentLifecycle.findOrCreate(snapshot);
            ingestionService.ingestSourceSnapshot(documentId, snapshot);
        } catch (final ali.ragab.saas_multi_tennant_app.exceptions.ResourceNotFoundException missing) {
            documentLifecycle.softDelete(KnowledgeSourceType.VENDOR_CATALOG, vendorId);
        } catch (final SourceSnapshotSupersededException stale) {
            log.info("Vendor catalog changed during snapshot preparation for tenant {}; source {} will be retried by its next event",
                    TenantContext.requireTenant(), vendorId);
        } catch (final RuntimeException failure) {
            log.error("Vendor catalog ingestion failed for tenant {} vendor {}",
                    TenantContext.requireTenant(), vendorId, failure);
        }
    }

    private void processPurchaseOrder(final String purchaseOrderId) {
        try {
            final KnowledgeSourceSnapshot snapshot = loadPurchaseOrderSnapshot(purchaseOrderId);
            if (snapshot.chunks().isEmpty()) {
                documentLifecycle.softDeleteIfSnapshotCurrent(snapshot);
                return;
            }
            final String documentId = documentLifecycle.findOrCreate(snapshot);
            ingestionService.ingestSourceSnapshot(documentId, snapshot);
        } catch (final SourceSnapshotSupersededException stale) {
            log.info("Purchase order source changed before ingestion completed for tenant {}; source {} will be retried by its next event",
                    TenantContext.requireTenant(), purchaseOrderId);
        } catch (final RuntimeException failure) {
            log.error("Purchase order ingestion failed for tenant {} order {}",
                    TenantContext.requireTenant(), purchaseOrderId, failure);
        }
    }

    /** Called by the tenant-aware reconciliation coordinator after it establishes TenantContext. */
    void refreshStockReportForCurrentTenant(final String productId) {
        processStockReport(productId, StockReportPeriod.currentUtcWeek());
    }

    /** Called by the tenant-aware reconciliation coordinator with a pinned UTC ISO-week period. */
    void refreshStockReportForCurrentTenant(final String productId, final StockReportPeriod period) {
        processStockReport(productId, period);
    }

    /** Called by reconciliation for active current-week stock report documents whose product is missing or deleted. */
    void reconcileDeletedStockReportForCurrentTenant(final String sourceRefId, final StockReportPeriod period) {
        final String suffix = ":" + period.key();
        if (sourceRefId == null || !sourceRefId.endsWith(suffix) || sourceRefId.length() <= suffix.length()) {
            return;
        }
        final String productId = sourceRefId.substring(0, sourceRefId.length() - suffix.length());
        if (productId.contains(":")) {
            documentLifecycle.softDelete(KnowledgeSourceType.STOCK_REPORT, sourceRefId);
            return;
        }
        processStockReport(productId, period);
    }

    private void processStockReport(final String productId) {
        processStockReport(productId, StockReportPeriod.currentUtcWeek());
    }

    private void processStockReport(final String productId, final StockReportPeriod period) {
        final String sourceRef = period.sourceReference(productId);
        try {
            final KnowledgeSourceSnapshot snapshot = snapshotService.loadStockReport(productId, period);
            final String documentId = documentLifecycle.findOrCreate(snapshot);
            ingestionService.ingestSourceSnapshot(documentId, snapshot);
        } catch (final ali.ragab.saas_multi_tennant_app.exceptions.ResourceNotFoundException missing) {
            documentLifecycle.softDelete(KnowledgeSourceType.STOCK_REPORT, sourceRef);
        } catch (final SourceSnapshotSupersededException stale) {
            log.info("Stock report changed during preparation for tenant {}; product {} will be retried",
                    TenantContext.requireTenant(), productId);
        } catch (final RuntimeException failure) {
            log.error("Stock report ingestion failed for tenant {} product {}",
                    TenantContext.requireTenant(), productId, failure);
        }
    }

    private KnowledgeSourceSnapshot loadVendorSnapshot(final String vendorId) {
        SourceSnapshotSupersededException last = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                return snapshotService.loadVendorCatalog(vendorId);
            } catch (final SourceSnapshotSupersededException stale) {
                last = stale;
            }
        }
        throw last == null ? new SourceSnapshotSupersededException() : last;
    }

    private KnowledgeSourceSnapshot loadPurchaseOrderSnapshot(final String purchaseOrderId) {
        SourceSnapshotSupersededException last = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                return snapshotService.loadPurchaseOrder(purchaseOrderId);
            } catch (final SourceSnapshotSupersededException stale) {
                last = stale;
            }
        }
        throw last == null ? new SourceSnapshotSupersededException() : last;
    }

    private void inTenant(final String tenantId, final String sourceKind, final String sourceId, final Runnable work) {
        final String previousTenant = TenantContext.getCurrentTenant();
        final String previousSchema = TenantContext.getCurrentSchema();
        try {
            final String schema = TenantSchemaName.validateTenantSchema(tenantSchemaResolver.resolveTenantSchema(tenantId));
            TenantContext.setCurrentTenant(tenantId);
            TenantContext.setCurrentSchema(schema);
            work.run();
        } catch (final RuntimeException failure) {
            log.error("Post-commit knowledge processing failed for tenant {} {} {}", tenantId, sourceKind, sourceId,
                    failure);
        } finally {
            if (previousTenant == null && previousSchema == null) {
                TenantContext.clearCurrentTenant();
            } else {
                TenantContext.setCurrentTenant(previousTenant);
                TenantContext.setCurrentSchema(previousSchema);
            }
        }
    }
}
