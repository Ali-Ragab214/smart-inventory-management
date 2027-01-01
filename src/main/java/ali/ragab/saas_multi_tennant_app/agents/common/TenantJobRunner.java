package ali.ragab.saas_multi_tennant_app.agents.common;

import ali.ragab.saas_multi_tennant_app.config.TenantContext;
import ali.ragab.saas_multi_tennant_app.config.TenantSchemaName;
import ali.ragab.saas_multi_tennant_app.config.TenantSchemaResolver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.function.Consumer;

/**
 * Iterates ACTIVE tenants with keyset pagination, binds and restores TenantContext explicitly,
 * and isolates failures so one failing tenant does not block subsequent tenants.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class TenantJobRunner {

    private static final int DEFAULT_BATCH_SIZE = 100;

    private final TenantSchemaResolver tenantSchemaResolver;

    public JobRunSummary runForAllActiveTenants(final String jobName, final Consumer<String> tenantAction) {
        int succeeded = 0;
        int failed = 0;
        String afterTenantId = null;
        List<String> tenantIds;

        do {
            tenantIds = tenantSchemaResolver.findActiveTenantIdsAfter(afterTenantId, DEFAULT_BATCH_SIZE);
            for (final String tenantId : tenantIds) {
                try {
                    runInTenant(tenantId, () -> tenantAction.accept(tenantId));
                    succeeded++;
                } catch (final RuntimeException ex) {
                    failed++;
                    log.error("Tenant job '{}' failed for tenant {}", jobName, tenantId, ex);
                }
            }
            if (!tenantIds.isEmpty()) {
                afterTenantId = tenantIds.getLast();
            }
        } while (tenantIds.size() == DEFAULT_BATCH_SIZE);

        return new JobRunSummary(succeeded, failed);
    }

    public void runInTenant(final String tenantId, final Runnable action) {
        final String previousTenant = TenantContext.getCurrentTenant();
        final String previousSchema = TenantContext.getCurrentSchema();
        try {
            final String schema = TenantSchemaName.validateTenantSchema(
                    tenantSchemaResolver.resolveTenantSchema(tenantId));
            TenantContext.setCurrentTenant(tenantId);
            TenantContext.setCurrentSchema(schema);
            action.run();
        } finally {
            if (previousTenant == null && previousSchema == null) {
                TenantContext.clearCurrentTenant();
            } else {
                TenantContext.setCurrentTenant(previousTenant);
                TenantContext.setCurrentSchema(previousSchema);
            }
        }
    }

    public record JobRunSummary(int succeeded, int failed) {
        public int total() {
            return succeeded + failed;
        }
    }
}
