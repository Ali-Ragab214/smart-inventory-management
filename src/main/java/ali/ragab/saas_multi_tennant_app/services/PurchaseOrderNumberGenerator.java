package ali.ragab.saas_multi_tennant_app.services;

import ali.ragab.saas_multi_tennant_app.config.TenantContext;
import ali.ragab.saas_multi_tennant_app.config.TenantSchemaName;
import ali.ragab.saas_multi_tennant_app.exceptions.TenantResolutionException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.Year;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class PurchaseOrderNumberGenerator {

    private static final Pattern VALID_TENANT_SCHEMA = Pattern.compile("^tenant_[a-z0-9_]{1,50}$");

    private final JdbcTemplate jdbcTemplate;

    public String nextReference() {
        final String schema = TenantContext.getCurrentSchema();
        if (schema == null || !VALID_TENANT_SCHEMA.matcher(schema).matches()) {
            throw new TenantResolutionException("Valid tenant schema context is required to generate PO reference");
        }
        final String quotedSchema = TenantSchemaName.quote(schema);
        final Long seqValue = jdbcTemplate.queryForObject(
                "SELECT nextval('" + quotedSchema + ".purchase_order_number_seq')",
                Long.class);
        if (seqValue == null) {
            throw new IllegalStateException("Failed to generate purchase order sequence value");
        }
        return String.format("PO-%d-%06d", Year.now().getValue(), seqValue);
    }
}
