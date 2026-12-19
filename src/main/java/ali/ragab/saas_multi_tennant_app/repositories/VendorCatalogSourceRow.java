package ali.ragab.saas_multi_tennant_app.repositories;

import java.math.BigDecimal;
import java.time.LocalDate;

public interface VendorCatalogSourceRow {
    String getVendorId();
    String getVendorName();
    String getProductId();
    String getProductName();
    String getSku();
    BigDecimal getUnitPrice();
    String getCurrency();
    Integer getMinimumOrderQuantity();
    Integer getLeadTimeDays();
    LocalDate getValidFrom();
    LocalDate getValidTo();
    Boolean getEntryActive();
    Boolean getProductActive();
    Boolean getProductDeleted();
    String getEntryId();
}
