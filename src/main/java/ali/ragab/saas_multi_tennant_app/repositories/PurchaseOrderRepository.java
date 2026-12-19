package ali.ragab.saas_multi_tennant_app.repositories;

import ali.ragab.saas_multi_tennant_app.entities.PurchaseOrder;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface PurchaseOrderRepository extends JpaRepository<PurchaseOrder, String>, JpaSpecificationExecutor<PurchaseOrder> {

    @EntityGraph(attributePaths = {"vendor", "lines", "lines.product"})
    Optional<PurchaseOrder> findByIdAndDeletedFalse(String id);

    Optional<PurchaseOrder> findByReferenceAndDeletedFalse(String reference);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT po FROM PurchaseOrder po WHERE po.id = :id AND po.deleted = false")
    Optional<PurchaseOrder> findByIdAndDeletedFalseForUpdate(@Param("id") String id);

    @Query(value = "SELECT DISTINCT po.id FROM purchase_orders po JOIN purchase_order_lines l ON l.purchase_order_id = po.id WHERE po.status = 'FINALIZED' AND po.deleted = false AND l.deleted = false AND l.product_id = :productId ORDER BY po.id", nativeQuery = true)
    List<String> findFinalizedIdsByLineProductId(@Param("productId") String productId);

    @Query(value = "SELECT id FROM purchase_orders WHERE vendor_id = :vendorId AND status = 'FINALIZED' AND deleted = false ORDER BY id", nativeQuery = true)
    List<String> findFinalizedIdsByVendorId(@Param("vendorId") String vendorId);

    @Query(value = "SELECT id FROM purchase_orders WHERE status = 'FINALIZED' AND deleted = false "
            + "AND id > COALESCE(:afterId, '') ORDER BY id LIMIT :batchSize", nativeQuery = true)
    List<String> findFinalizedIdsAfter(@Param("afterId") String afterId, @Param("batchSize") int batchSize);

    @Query(value = "SELECT po.id AS \"orderId\", po.reference AS \"orderReference\", v.id AS \"vendorId\", "
            + "v.name AS \"vendorName\", p.id AS \"productId\", p.name AS \"productName\", "
            + "p.reference AS \"sku\", l.id AS \"lineId\", l.quantity AS \"quantity\", "
            + "l.unit_price AS \"unitPrice\", po.currency AS \"currency\", po.finalized_at AS \"finalizedAt\" "
            + "FROM purchase_orders po JOIN vendors v ON v.id = po.vendor_id "
            + "JOIN purchase_order_lines l ON l.purchase_order_id = po.id "
            + "JOIN products p ON p.id = l.product_id "
            + "WHERE po.id = :id AND po.status = 'FINALIZED' AND po.deleted = false AND l.deleted = false "
            + "ORDER BY l.id", nativeQuery = true)
    List<PurchaseOrderSourceRow> findFinalizedSourceRows(@Param("id") String id);

    @Query(value = "SELECT id FROM purchase_orders WHERE id = :id AND deleted = false FOR UPDATE", nativeQuery = true)
    Optional<String> lockSourceOrder(@Param("id") String id);
}
