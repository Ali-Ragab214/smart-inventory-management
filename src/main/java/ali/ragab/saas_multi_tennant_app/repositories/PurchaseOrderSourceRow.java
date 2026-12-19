package ali.ragab.saas_multi_tennant_app.repositories;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public interface PurchaseOrderSourceRow {
    String getOrderId();
    String getOrderReference();
    String getVendorId();
    String getVendorName();
    String getProductId();
    String getProductName();
    String getSku();
    String getLineId();
    Integer getQuantity();
    BigDecimal getUnitPrice();
    String getCurrency();
    LocalDateTime getFinalizedAt();
}
