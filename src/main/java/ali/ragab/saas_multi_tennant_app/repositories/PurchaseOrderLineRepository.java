package ali.ragab.saas_multi_tennant_app.repositories;

import ali.ragab.saas_multi_tennant_app.entities.PurchaseOrderLine;
import ali.ragab.saas_multi_tennant_app.entities.PurchaseOrderStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface PurchaseOrderLineRepository extends JpaRepository<PurchaseOrderLine, String> {

    Optional<PurchaseOrderLine> findByPurchaseOrderIdAndProductIdAndDeletedFalse(
            String purchaseOrderId, String productId);

    @Query("SELECT l FROM PurchaseOrderLine l " +
            "JOIN FETCH l.purchaseOrder po " +
            "WHERE po.vendor.id = :vendorId " +
            "AND l.product.id = :productId " +
            "AND po.status IN :statuses " +
            "AND po.deleted = false " +
            "AND l.deleted = false " +
            "ORDER BY po.createdAt DESC")
    List<PurchaseOrderLine> findPriceHistory(
            @Param("vendorId") String vendorId,
            @Param("productId") String productId,
            @Param("statuses") List<PurchaseOrderStatus> statuses);
}
