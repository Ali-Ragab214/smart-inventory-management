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

    @Query(value = "SELECT id FROM purchase_order_lines WHERE purchase_order_id = :id AND deleted = false ORDER BY id", nativeQuery = true)
    List<String> findSourceLineIds(@Param("id") String purchaseOrderId);

    @Query("SELECT l.product.id FROM PurchaseOrderLine l WHERE l.purchaseOrder.id = :id AND l.deleted = false ORDER BY l.product.id")
    List<String> findProductIdsByPurchaseOrderIdAndDeletedFalse(@Param("id") String purchaseOrderId);

    @Query(value = "SELECT id FROM purchase_order_lines WHERE id = :id AND deleted = false FOR UPDATE", nativeQuery = true)
    Optional<String> lockSourceLine(@Param("id") String id);

    @Query("SELECT l FROM PurchaseOrderLine l " +
            "JOIN FETCH l.purchaseOrder po " +
            "WHERE po.vendor.id = :vendorId " +
            "AND l.product.id = :productId " +
            "AND po.status IN :statuses " +
            "AND po.deleted = false " +
            "AND l.deleted = false " +
            "ORDER BY COALESCE(po.finalizedAt, po.approvedAt, po.createdAt) DESC, po.createdAt DESC, l.id DESC")
    List<PurchaseOrderLine> findPriceHistory(
            @Param("vendorId") String vendorId,
            @Param("productId") String productId,
            @Param("statuses") List<PurchaseOrderStatus> statuses);
}
