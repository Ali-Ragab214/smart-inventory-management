package ali.ragab.saas_multi_tennant_app.agents.common;

import ali.ragab.saas_multi_tennant_app.config.TenantContext;
import ali.ragab.saas_multi_tennant_app.config.TenantSchemaResolver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TenantJobRunnerTest {

    @AfterEach
    void tearDown() {
        TenantContext.clearCurrentTenant();
    }

    @Test
    @DisplayName("Iterates active tenants independently, isolates failures, and clears TenantContext")
    void isolatesFailuresAndRestoresContext() {
        final TenantSchemaResolver resolver = mock(TenantSchemaResolver.class);
        when(resolver.findActiveTenantIdsAfter(null, 100)).thenReturn(List.of("tenant-a", "tenant-b"));
        when(resolver.resolveTenantSchema("tenant-a")).thenReturn("tenant_a");
        when(resolver.resolveTenantSchema("tenant-b")).thenReturn("tenant_b");

        final TenantJobRunner runner = new TenantJobRunner(resolver);
        final List<String> seen = new ArrayList<>();

        final TenantJobRunner.JobRunSummary summary = runner.runForAllActiveTenants("test-job", tenantId -> {
            seen.add(TenantContext.getCurrentTenant() + ":" + TenantContext.getCurrentSchema());
            if ("tenant-a".equals(tenantId)) {
                throw new RuntimeException("boom in A");
            }
        });

        assertEquals(List.of("tenant-a:tenant_a", "tenant-b:tenant_b"), seen);
        assertEquals(1, summary.succeeded());
        assertEquals(1, summary.failed());
        assertNull(TenantContext.getCurrentTenant());
        assertNull(TenantContext.getCurrentSchema());
    }
}
