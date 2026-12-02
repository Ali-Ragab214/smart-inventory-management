package ali.ragab.saas_multi_tennant_app.services;

import ali.ragab.saas_multi_tennant_app.config.TenantContext;
import ali.ragab.saas_multi_tennant_app.exceptions.TenantResolutionException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Year;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PurchaseOrderNumberGeneratorTest {

    @Mock
    private JdbcTemplate jdbcTemplate;

    @AfterEach
    void tearDown() {
        TenantContext.clearCurrentTenant();
    }

    @Test
    @DisplayName("Generates schema-qualified PO reference formatted as PO-YYYY-NNNNNN")
    void nextReferenceFormatsSequence() {
        TenantContext.setCurrentSchema("tenant_acme");
        when(jdbcTemplate.queryForObject(
                "SELECT nextval('\"tenant_acme\".purchase_order_number_seq')", Long.class))
                .thenReturn(42L);

        final PurchaseOrderNumberGenerator generator = new PurchaseOrderNumberGenerator(jdbcTemplate);
        final String reference = generator.nextReference();

        assertEquals(String.format("PO-%d-000042", Year.now().getValue()), reference);
        verify(jdbcTemplate).queryForObject("SELECT nextval('\"tenant_acme\".purchase_order_number_seq')", Long.class);
    }

    @Test
    @DisplayName("Fails closed when tenant schema context is missing or invalid")
    void failsClosedWithoutValidSchema() {
        final PurchaseOrderNumberGenerator generator = new PurchaseOrderNumberGenerator(jdbcTemplate);

        assertThrows(TenantResolutionException.class, generator::nextReference);

        TenantContext.setCurrentSchema("public; DROP TABLE users");
        assertThrows(TenantResolutionException.class, generator::nextReference);
    }
}
